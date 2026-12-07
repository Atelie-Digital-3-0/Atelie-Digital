package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.audit.AccountAuditTrail;
import br.com.ateliedigital.accounts.dto.AccountRequests.CompleteAccountRequest;
import br.com.ateliedigital.accounts.dto.AccountRequests.CreateAccountRequest;
import br.com.ateliedigital.accounts.dto.AccountRequests.UpdateAccountRequest;
import br.com.ateliedigital.accounts.dto.AccountResponses.AccountResponse;
import br.com.ateliedigital.accounts.integration.keycloak.KeycloakAdminClient;
import br.com.ateliedigital.accounts.mapper.AccountMapper;
import br.com.ateliedigital.accounts.mapper.AddressMapper;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.model.Address;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.outbox.OutboxManagement;
import br.com.ateliedigital.storage.event.StorageObjectDeletionHandler;
import br.com.ateliedigital.storage.event.StorageObjectDeletionPayload;
import br.com.ateliedigital.storage.service.StorageService;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountService {
    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accountRepository;
    private final KeycloakAdminClient keycloakAdminClient;
    private final AccountAuditTrail auditTrail;
    private final AccountMapper mapper;
    private final AddressMapper addressMapper;
    private final StorageService storageService;
    private final OutboxManagement outboxManagement;

    public AccountService(
            AccountRepository accountRepository,
            KeycloakAdminClient keycloakAdminClient,
            AccountAuditTrail auditTrail,
            AccountMapper mapper,
            AddressMapper addressMapper,
            StorageService storageService,
            OutboxManagement outboxManagement) {
        this.accountRepository = accountRepository;
        this.keycloakAdminClient = keycloakAdminClient;
        this.auditTrail = auditTrail;
        this.mapper = mapper;
        this.addressMapper = addressMapper;
        this.storageService = storageService;
        this.outboxManagement = outboxManagement;
    }

    @Transactional
    public AccountResponse create(CreateAccountRequest request) {
        if (accountRepository.existsByCpf(request.cpf()) || accountRepository.existsByEmailIgnoreCase(request.email())) {
            throw new RuleConflit("CPF or email is already registered");
        }
        UUID keycloakId = keycloakAdminClient.createUser(request.email(), request.firstName(), request.lastName());
        Account saved;
        try {
            Account account = mapper.toEntity(request);
            account.setKeycloakId(keycloakId);

            saved = accountRepository.saveAndFlush(account);
            auditTrail.accountCreated(saved);
            keycloakAdminClient.sendAccountSetupEmail(keycloakId);
        } catch (RuntimeException exception) {
            // Sem a conta local ou sem o e-mail de cadastro o usuario nao consegue acessar:
            // remove o usuario do Keycloak para permitir um novo cadastro com o mesmo e-mail.
            deleteKeycloakUserQuietly(keycloakId, exception);
            throw exception;
        }

        // Cobre as falhas posteriores, inclusive no commit (inclusive na gravacao da outbox).
        onRollback(() -> keycloakAdminClient.deleteUser(keycloakId));

        return response(saved);
    }

    @Transactional(readOnly = true)
    public Account getCurrent(JwtAuthenticationToken authentication) {
        return accountRepository.findByKeycloakId(keycloakId(authentication))
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
    }

    @Transactional(readOnly = true)
    public Optional<UUID> findAccountIdByKeycloakId(UUID keycloakId) {
        return accountRepository.findByKeycloakId(keycloakId).map(Account::getId);
    }

    @Transactional(readOnly = true)
    public AccountResponse getCurrentResponse(JwtAuthenticationToken authentication) {
        return response(getCurrent(authentication));
    }

    @Transactional
    public AccountResponse updateCurrent(
            JwtAuthenticationToken authentication,
            UpdateAccountRequest request
    ) {
        Account account = getCurrent(authentication);
        // PATCH parcial: campos ausentes (null) nao alteram a conta.
        boolean emailChanged = request.email() != null && !account.getEmail().equalsIgnoreCase(request.email());
        if (emailChanged && accountRepository.existsByEmailIgnoreCase(request.email())) {
            throw new RuleConflit("Email is already registered");
        }

        String oldEmail = account.getEmail();
        Map<String, String> before = auditTrail.snapshot(account);

        mapper.updateEntity(request, account);

        Account saved = accountRepository.saveAndFlush(account);
        auditTrail.accountUpdated(before, saved);

        if (emailChanged) {
            // O e-mail e o login no realm: mantem o Keycloak sincronizado (falha aqui desfaz a transacao).
            UUID keycloakId = saved.getKeycloakId();
            keycloakAdminClient.updateEmail(keycloakId, saved.getEmail());
            onRollback(() -> keycloakAdminClient.updateEmail(keycloakId, oldEmail));
        }

        return response(saved);
    }

    /**
     * Completa o cadastro do usuario autenticado. Usuarios que se cadastraram pela tela do Keycloak
     * ou pelo login com Google ainda nao possuem conta local: ela e criada a partir do token.
     */
    @Transactional
    public AccountResponse completeCurrent(
            JwtAuthenticationToken authentication,
            CompleteAccountRequest request
    ){
        UUID keycloakId = keycloakId(authentication);
        Account account = accountRepository.findByKeycloakId(keycloakId).orElse(null);
        boolean newAccount = account == null;
        if (newAccount) {
            String email = authentication.getToken().getClaimAsString("email");
            if (email == null || email.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "JWT has no email claim");
            }
            if (accountRepository.existsByEmailIgnoreCase(email)) {
                throw new RuleConflit("Email is already registered");
            }
            account = new Account();
            account.setKeycloakId(keycloakId);
            account.setEmail(email);
        }

        Map<String, String> before = newAccount ? null : auditTrail.snapshot(account);
        // Por identidade: o endereco novo ainda nao tem id e o merge o substitui por outra instancia.
        Map<Address, Map<String, String>> addressesBefore = new IdentityHashMap<>();
        account.getAddresses().forEach(address -> addressesBefore.put(address, auditTrail.snapshot(address)));

        String oldCpf = account.getCpf();
        if (!request.cpf().equals(oldCpf) && accountRepository.existsByCpf(request.cpf())) {
            throw new RuleConflit("CPF is already registered");
        }

        mapper.completeEntity(request, account);
        applyCompletionAddress(account, addressMapper.toEntity(request.address()));

        Account saved = accountRepository.save(account);

        if (newAccount) {
            auditTrail.accountCreated(saved);
        } else {
            auditTrail.accountUpdated(before, saved);
        }
        for (Address address : saved.getAddresses()) {
            Map<String, String> addressBefore = addressesBefore.get(address);
            if (addressBefore == null) {
                auditTrail.addressCreated(address);
            } else {
                auditTrail.addressUpdated(addressBefore, address);
            }
        }

        return response(saved);
    }

    @Transactional
    public AccountResponse uploadProfileImage(JwtAuthenticationToken authentication, MultipartFile image) {
        Account account = getCurrent(authentication);
        String newKey = storageService.upload(image, "accounts/" + account.getId() + "/profile");
        onRollback(() -> storageService.delete(newKey));
        String oldKey = account.getProfileImage();
        account.setProfileImage(newKey);
        accountRepository.saveAndFlush(account);
        enqueueImageDeletion(oldKey, account.getId());
        return response(account);
    }

    @Transactional
    public AccountResponse removeProfileImage(JwtAuthenticationToken authentication) {
        Account account = getCurrent(authentication);
        String oldKey = account.getProfileImage();
        if (oldKey == null) return response(account);
        account.setProfileImage(null);
        accountRepository.saveAndFlush(account);
        enqueueImageDeletion(oldKey, account.getId());
        return response(account);
    }

    private void enqueueImageDeletion(String key, UUID accountId) {
        if (key != null && !key.isBlank()) {
            outboxManagement.enqueue("ACCOUNT", accountId, StorageObjectDeletionHandler.EVENT_TYPE,
                    new StorageObjectDeletionPayload(key));
        }
    }

    private AccountResponse response(Account account) {
        AccountResponse base = mapper.toResponse(account);
        if (account.getProfileImage() == null) return base;
        return new AccountResponse(base.id(), base.keycloakId(), base.firstName(), base.lastName(),
                base.cellphone(), base.dateOfBirth(), base.cpf(), base.email(), base.bio(),
                base.addresses(), storageService.getPublicUrl(account.getProfileImage()));
    }

    /**
     * O endereco do formulario de cadastro e idempotente: se a conta ja tem um endereco equivalente ele e reaproveitado
     * (repetir o {@code PUT /me/complete} nao cria duplicatas); caso contrario e adicionado.
     */
    private void applyCompletionAddress(Account account, Address address) {
        Address existing = account.getAddresses().stream()
                .filter(address::sameLocationAs)
                .findFirst()
                .orElse(null);
        if (existing != null) {
            if (address.isMain() && !existing.isMain()) {
                demoteMainAddresses(account, existing);
                existing.setMain(true);
            }
            return;
        }
        if (account.getAddresses().isEmpty()) {
            address.setMain(true);
        } else if (address.isMain()) {
            demoteMainAddresses(account, null);
        }
        account.addAddress(address);
    }

    /** Remove o status de principal dos demais e o persiste antes do novo principal (indice unico parcial). */
    private void demoteMainAddresses(Account account, Address except) {
        boolean changed = false;
        for (Address current : account.getAddresses()) {
            if (current != except && current.isMain()) {
                current.setMain(false);
                changed = true;
            }
        }
        if (changed) {
            accountRepository.flush();
        }
    }

    @Transactional
    public void grantArtisanRole(UUID keycloakId) {
        Account account = accountRepository.findByKeycloakId(keycloakId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        if (keycloakAdminClient.grantArtisanRole(keycloakId)) {
            // Sem o log, a concessao e desfeita: assim uma nova tentativa volta a conceder o papel e a registra-lo.
            onRollback(() -> keycloakAdminClient.revokeArtisanRole(keycloakId));
            auditTrail.artisanRoleGranted(account.getId());
        }
    }

    /** Desfaz no Keycloak, que nao participa da transacao, caso o banco nao confirme a operacao. */
    private void onRollback(Runnable compensation) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_UNKNOWN) {
                    // Pode ter havido commit: desfazer no Keycloak poderia apagar dados validos.
                    log.error("Unknown transaction outcome: Keycloak and database may be inconsistent");
                } else if (status == STATUS_ROLLED_BACK) {
                    try {
                        compensation.run();
                    } catch (RuntimeException exception) {
                        log.error("Failed to revert Keycloak change after rollback", exception);
                    }
                }
            }
        });
    }

    private void deleteKeycloakUserQuietly(UUID keycloakId, RuntimeException cause) {
        try {
            keycloakAdminClient.deleteUser(keycloakId);
        } catch (RuntimeException deleteException) {
            cause.addSuppressed(deleteException);
        }
    }

    public static UUID keycloakId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "JWT subject is not a Keycloak UUID");
        }
    }
}
