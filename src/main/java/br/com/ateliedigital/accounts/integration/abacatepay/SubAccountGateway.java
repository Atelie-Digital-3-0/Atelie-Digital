package br.com.ateliedigital.accounts.integration.abacatepay;

public interface SubAccountGateway {
    SubAccount create(CreateSubAccount request);
    SubAccount get(String providerId);
    java.util.Optional<SubAccount> findByExternalId(String externalId);

    record CreateSubAccount(String name, String taxId, String externalId) {}
    record SubAccount(String providerId, String taxId, String externalId,
                      long availableBalance, long blockedBalance, boolean development) {}
}
