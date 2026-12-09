package br.com.ateliedigital.store.unit.event;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.store.event.StoreCreatedHandler;
import br.com.ateliedigital.store.event.StoreCreatedPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Teste unitario do handler do evento {@code STORE_CREATED} da outbox: concede o papel ARTISAN ao dono da loja.
 * <p>
 * Usa o mesmo {@code SNAKE_CASE} da aplicacao, pois a outbox grava o payload com o ObjectMapper do Spring e o handler
 * o le com o mesmo ObjectMapper (ida e volta). Tecnica: <b>classes de equivalencia</b> do payload (completo, sem
 * loja, sem dono, vazio).
 */
class StoreCreatedHandlerTest {
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();

    private AccountManagement accounts;
    private StoreCreatedHandler handler;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountManagement.class);
        handler = new StoreCreatedHandler(accounts, MAPPER);
    }

    @Test
    @DisplayName("atende o tipo de evento STORE_CREATED")
    void eventType() {
        assertThat(handler.eventType()).isEqualTo("STORE_CREATED").isEqualTo(StoreCreatedHandler.EVENT_TYPE);
    }

    @Test
    @DisplayName("payload gravado pela outbox (ida e volta) concede ARTISAN ao dono")
    void grantsArtisanRoleFromOutboxPayload() {
        Map<String, Object> payload = MAPPER.convertValue(new StoreCreatedPayload(STORE_ID, OWNER),
                new TypeReference<Map<String, Object>>() { });
        assertThat(payload).containsKeys("store_id", "keycloak_id");

        handler.handle(payload);

        verify(accounts).grantArtisanRole(OWNER);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPayloads")
    @DisplayName("payload incompleto -> IllegalArgumentException e nenhum papel concedido")
    void rejectsIncompletePayload(String description, Map<String, Object> payload) {
        assertThatThrownBy(() -> handler.handle(payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid STORE_CREATED event payload");
        verifyNoInteractions(accounts);
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> invalidPayloads() {
        Map<String, Object> withoutOwner = new HashMap<>(Map.of("store_id", STORE_ID.toString()));
        Map<String, Object> withoutStore = new HashMap<>(Map.of("keycloak_id", OWNER.toString()));
        return Stream.of(
                org.junit.jupiter.params.provider.Arguments.of("sem keycloak_id", withoutOwner),
                org.junit.jupiter.params.provider.Arguments.of("sem store_id", withoutStore),
                org.junit.jupiter.params.provider.Arguments.of("vazio", Map.of()));
    }
}
