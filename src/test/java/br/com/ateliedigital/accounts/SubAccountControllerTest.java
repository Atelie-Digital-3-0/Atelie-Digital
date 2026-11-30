package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.controller.SubAccountController;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.service.SubAccountService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SubAccountControllerTest {
    @Test void requestsUseAuthenticatedOwnerAndNeverTakeOwnerFromPayload() {
        var service = mock(SubAccountService.class);
        var token = mock(JwtAuthenticationToken.class);
        var store = UUID.randomUUID();
        var owner = UUID.randomUUID();
        when(token.getName()).thenReturn(owner.toString());
        var view = new SubAccountService.View(store, SubAccount.Status.ACTIVE, "sacc_123");
        when(service.provision(store, owner)).thenReturn(view);
        when(service.get(store, owner)).thenReturn(view);
        var controller = new SubAccountController(service);
        assertEquals(view, controller.provision(store, token).getBody());
        assertEquals(view, controller.get(store, token).getBody());
        verify(service).provision(store, owner);
        verify(service).get(store, owner);
    }
}
