package br.com.ateliedigital.store.unit.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.store.model.AddressModel;
import br.com.ateliedigital.store.model.StoreModel;
import br.com.ateliedigital.store.repository.AddressRepository;
import br.com.ateliedigital.store.repository.StoreRepository;
import br.com.ateliedigital.store.service.StoreOwnershipImpl;
import br.com.ateliedigital.store.service.StoreShippingOriginsImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Testes unitarios das portas que o modulo store expoe ao modulo orders: posse da loja ({@link StoreOwnershipImpl})
 * e endereco de origem do frete ({@link StoreShippingOriginsImpl}). Repositorios mockados, sem banco.
 * <p>
 * Tecnica: <b>classes de equivalencia</b> (loja ativa do dono, loja de outro dono, loja inexistente/removida,
 * endereco ausente) e verificacao do snapshot JSON gravado no pedido.
 */
class StoreOwnershipAndOriginTest {
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000c003");

    @Nested
    @DisplayName("StoreOwnershipImpl")
    class Ownership {
        private StoreRepository stores;
        private StoreOwnershipImpl ownership;
        private StoreModel store;

        @BeforeEach
        void setUp() {
            stores = mock(StoreRepository.class);
            ownership = new StoreOwnershipImpl(stores);
            store = mock(StoreModel.class);
            when(store.getId()).thenReturn(STORE_ID);
            when(store.getArtisanId()).thenReturn(OWNER.toString());
        }

        @Test
        @DisplayName("dono da loja ativa passa em requireOwner e ownerId devolve o sub do dono")
        void owner() {
            when(stores.findByIdAndDeletedAtIsNull(STORE_ID)).thenReturn(Optional.of(store));

            assertThatCode(() -> ownership.requireOwner(STORE_ID, OWNER)).doesNotThrowAnyException();
            assertThat(ownership.ownerId(STORE_ID)).isEqualTo(OWNER);
        }

        @Test
        @DisplayName("outro usuario -> AccessDeniedException (403)")
        void notOwner() {
            when(stores.findByIdAndDeletedAtIsNull(STORE_ID)).thenReturn(Optional.of(store));

            assertThatThrownBy(() -> ownership.requireOwner(STORE_ID, OTHER))
                    .isInstanceOf(AccessDeniedException.class).hasMessage("You do not own this store");
        }

        @Test
        @DisplayName("loja inexistente ou removida -> 404 em requireOwner, ownerId e ownedStoreId")
        void missingStore() {
            when(stores.findByIdAndDeletedAtIsNull(STORE_ID)).thenReturn(Optional.empty());
            when(stores.findByArtisanIdAndDeletedAtIsNull(OTHER.toString())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> ownership.requireOwner(STORE_ID, OWNER)).isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Store not found");
            assertThatThrownBy(() -> ownership.ownerId(STORE_ID)).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> ownership.ownedStoreId(OTHER)).isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("ownedStoreId devolve a loja ativa do artesao")
        void ownedStore() {
            when(stores.findByArtisanIdAndDeletedAtIsNull(OWNER.toString())).thenReturn(Optional.of(store));

            assertThat(ownership.ownedStoreId(OWNER)).isEqualTo(STORE_ID);
        }
    }

    @Nested
    @DisplayName("StoreShippingOriginsImpl")
    class Origin {
        private AddressRepository addresses;
        private StoreShippingOriginsImpl origins;
        private AddressModel address;
        private StoreModel store;

        @BeforeEach
        void setUp() {
            addresses = mock(AddressRepository.class);
            origins = new StoreShippingOriginsImpl(addresses);
            store = mock(StoreModel.class);
            address = mock(AddressModel.class);
            when(address.getStore()).thenReturn(store);
            when(address.getZipCode()).thenReturn("59900-000");
            when(address.getStreet()).thenReturn("Rua Principal");
            when(address.getNumber()).thenReturn("10");
            when(address.getNeighborhood()).thenReturn("Centro");
            when(address.getCity()).thenReturn("Pau dos Ferros");
            when(address.getState()).thenReturn("RN");
        }

        @Test
        @DisplayName("loja ativa: CEP sem mascara e snapshot JSON com o endereco completo")
        void activeStore() {
            when(addresses.findByStore_Id(STORE_ID)).thenReturn(Optional.of(address));

            var origin = origins.origin(STORE_ID);

            assertThat(origin.postalCode()).isEqualTo("59900000");
            JsonNode snapshot = JsonMapper.builder().build().readTree(origin.snapshot());
            assertThat(snapshot.get("postalCode").asString()).isEqualTo("59900000");
            assertThat(snapshot.get("street").asString()).isEqualTo("Rua Principal");
            assertThat(snapshot.get("number").asString()).isEqualTo("10");
            assertThat(snapshot.get("neighborhood").asString()).isEqualTo("Centro");
            assertThat(snapshot.get("city").asString()).isEqualTo("Pau dos Ferros");
            assertThat(snapshot.get("state").asString()).isEqualTo("RN");
        }

        @Test
        @DisplayName("loja removida -> 404 Store not active")
        void deletedStore() {
            when(store.getDeletedAt()).thenReturn(LocalDateTime.of(2026, 11, 1, 10, 0));
            when(addresses.findByStore_Id(STORE_ID)).thenReturn(Optional.of(address));

            assertThatThrownBy(() -> origins.origin(STORE_ID)).isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Store not active");
        }

        @Test
        @DisplayName("loja sem endereco -> 404 Store origin not found")
        void missingAddress() {
            when(addresses.findByStore_Id(STORE_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> origins.origin(STORE_ID)).isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Store origin not found");
        }
    }
}
