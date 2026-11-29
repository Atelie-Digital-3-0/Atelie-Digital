package br.com.ateliedigital.store.integration.repository;

import br.com.ateliedigital.store.model.AddressModel;
import br.com.ateliedigital.store.model.CategoryModel;
import br.com.ateliedigital.store.model.StoreModel;
import br.com.ateliedigital.store.repository.AddressRepository;
import br.com.ateliedigital.store.repository.CategoryRepository;
import br.com.ateliedigital.store.repository.StoreRepository;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class StoreRepositoryIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private StoreRepository storeRepository;

    @Autowired
    private AddressRepository addressRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @Transactional
    void shouldPersistStoreAndAddressThroughStoreAddressId() {
        CategoryModel category = new CategoryModel();
        category.setName("Integration category " + UUID.randomUUID());
        category = categoryRepository.saveAndFlush(category);

        AddressModel address = new AddressModel();
        address.setStreet("Praça da Sé");
        address.setNumber("100");
        address.setNeighborhood("Sé");
        address.setCity("São Paulo");
        address.setState("SP");
        address.setZipCode("01001-000");

        StoreModel store = new StoreModel();
        store.setArtisanId(UUID.randomUUID().toString());
        store.setName("Ateliê de integração");
        store.setPhone("11987654321");
        store.setEmail("store-" + UUID.randomUUID() + "@example.com");
        store.setCategory(category);
        store.setAddress(address);
        address.setStore(store);

        StoreModel savedStore = storeRepository.saveAndFlush(store);
        UUID storeId = savedStore.getId();
        UUID addressId = address.getId();

        assertNotNull(storeId);
        assertNotNull(addressId);

        entityManager.clear();

        StoreModel persistedStore = storeRepository.findByIdAndDeletedAtIsNull(storeId)
                .orElseThrow();
        AddressModel persistedAddress = addressRepository.findByStore_Id(storeId)
                .orElseThrow();

        assertEquals(addressId, persistedStore.getAddress().getId());
        assertEquals(storeId, persistedAddress.getStore().getId());
    }
}
