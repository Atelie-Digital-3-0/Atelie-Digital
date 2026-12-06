package br.com.ateliedigital.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/** Loja gravada direto no banco, para os testes de integracao que nao dependem do armazenamento nem do ViaCEP. */
public record StoreFixture(UUID storeId, UUID addressId) {

    public static StoreFixture insert(JdbcTemplate jdbc, UUID artisanId) {
        UUID categoryId = UUID.randomUUID();
        UUID storeId = UUID.randomUUID();
        UUID addressId = UUID.randomUUID();
        jdbc.update("INSERT INTO store.categories (id, name) VALUES (?, ?)", categoryId, "Categoria " + categoryId);
        jdbc.update("""
                INSERT INTO store.store_addresses (id, street, address_number, neighborhood, city, state, zip_code)
                VALUES (?, 'Rua das Flores', '100', 'Centro', 'Natal', 'RN', '59000-000')
                """, addressId);
        jdbc.update("""
                INSERT INTO store.stores (id, artisan_id, category_id, address_id, name, phone, email)
                VALUES (?, ?, ?, ?, 'Atelie das Flores', '(84) 99999-9999', 'contato@teste.dev')
                """, storeId, artisanId.toString(), categoryId, addressId);
        return new StoreFixture(storeId, addressId);
    }
}
