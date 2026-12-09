package br.com.ateliedigital.cart.service;

import br.com.ateliedigital.cart.config.CartProperties;
import br.com.ateliedigital.cart.dto.CartRequests.AddCartItemRequest;
import br.com.ateliedigital.cart.dto.CartRequests.UpdateCartItemRequest;
import br.com.ateliedigital.cart.dto.CartResponses.CartItemResponse;
import br.com.ateliedigital.cart.dto.CartResponses.CartItemStatus;
import br.com.ateliedigital.cart.dto.CartResponses.CartResponse;
import br.com.ateliedigital.cart.dto.CartResponses.RemovalReason;
import br.com.ateliedigital.cart.mapper.CartMapper;
import br.com.ateliedigital.cart.model.CartItem;
import br.com.ateliedigital.cart.repository.CartRepository;
import br.com.ateliedigital.cart.repository.CartRepository.ItemChange;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.product.ProductManagement;
import br.com.ateliedigital.product.ProductVariationDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Testes unitarios das regras do carrinho ({@link CartService}).
 * <p>
 * Repositorio (Redis) e modulo product ({@link ProductManagement}) sao mockados; o {@link CartMapper} e real porque e uma funcao pura. O relogio e
 * fixo para as datas serem deterministicas.
 * <p>
 * Tecnicas: <b>particao em classes de equivalencia</b> (variacao disponivel/indisponivel/id que nao e UUID; item novo/existente),
 * <b>analise de valor-limite</b> (limite por item = 10, limite de itens distintos = 3, estoque) e
 * <b>cobertura de decisoes</b> (todos os ramos de {@code addItem}, {@code updateItem} e {@code getCart}).
 */
@ExtendWith(MockitoExtension.class)
class CartServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");
    private static final Instant ADDED = Instant.parse("2026-11-19T10:00:00Z");
    private static final UUID USER = UUID.fromString("5f1c3a52-8d2e-4a7b-9c41-0e6f2b7d9a10");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a0");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b0");
    private static final String V1 = variant(1);
    private static final String V2 = variant(2);
    private static final String V3 = variant(3);
    private static final String V4 = variant(4);
    private static final String V7 = variant(7);

    /** Limites pequenos para os valores-limite caberem nos dados de teste. */
    private static final int MAX_QUANTITY = 10;
    private static final int MAX_DISTINCT = 3;

    @Mock
    private CartRepository cartRepository;
    @Mock
    private ProductManagement productManagement;

    private CartService service;

    @BeforeEach
    void setUp() {
        service = new CartService(cartRepository, productManagement, new CartMapper(),
                new CartProperties(MAX_QUANTITY, MAX_DISTINCT, "cart:"), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    // =====================================================================================================
    @Nested
    @DisplayName("addItem: adicionar item")
    class AddItem {

        @Test
        @DisplayName("Item novo e gravado com o snapshot da variacao e added_at = updated_at = agora")
        void addsNewItemWithProductSnapshot() {
            available(V7, "49.90", 5);
            simulateSave(null, 0);

            CartItemResponse response = service.addItem(USER, new AddCartItemRequest(V7, 2));

            assertThat(response.quantity()).isEqualTo(2);
            assertThat(response.unitPrice()).isEqualByComparingTo("49.90");
            assertThat(response.subtotal()).isEqualByComparingTo("99.80");
            assertThat(response.status()).isEqualTo(CartItemStatus.AVAILABLE);
            assertThat(response.addedAt()).isEqualTo(NOW);
            assertThat(response.updatedAt()).isEqualTo(NOW);

            CartItem saved = savedItem(null, 0);
            assertThat(saved).isEqualTo(new CartItem(V7, PRODUCT_ID.toString(), STORE_ID.toString(), 2,
                    new BigDecimal("49.90"), "SKU-1", "azul", "M", NOW, NOW));
        }

        @Test
        @DisplayName("O item e gravado sob o id da variante informado, no carrinho do usuario do token")
        void savesUnderTheUserAndVariantKey() {
            available(V7, "49.90", 5);
            simulateSave(null, 0);

            service.addItem(USER, new AddCartItemRequest(V7, 1));

            verify(cartRepository).save(eq(USER), eq(V7), any());
        }

        @Test
        @DisplayName("Item ja existente: soma a quantidade, mantem added_at e renova o preco do snapshot")
        void existingItemSumsQuantityAndRefreshesSnapshot() {
            available(V7, "55.00", 10);
            simulateSave(item(V7, 2, "49.90"), 1);

            CartItemResponse response = service.addItem(USER, new AddCartItemRequest(V7, 3));

            assertThat(response.quantity()).isEqualTo(5);
            assertThat(response.unitPrice()).isEqualByComparingTo("55.00");
            assertThat(response.previousUnitPrice()).isNull();
            assertThat(response.status()).isEqualTo(CartItemStatus.AVAILABLE);
            assertThat(response.addedAt()).isEqualTo(ADDED);
            assertThat(response.updatedAt()).isEqualTo(NOW);
        }

        /**
         * Valor-limite do maximo por item (10), com estoque folgado para isolar a regra. A soma que passa do limite e
         * ajustada a ele; so recusa quando o item ja esta no limite. {@code esperado = -1} indica recusa.
         */
        @ParameterizedTest(name = "[{index}] no carrinho={0} + pedido={1} -> quantidade={2}")
        @CsvSource({
                "0, 1,  1",      // minimo valido
                "0, 9,  9",      // limite - 1
                "0, 10, 10",     // exatamente no limite
                "0, 11, 10",     // limite + 1: ajustado ao limite
                "9, 1,  10",     // soma exatamente no limite
                "9, 2,  10",     // soma no limite + 1: ajustada
                "10, 1, -1"      // item ja no limite: recusa
        })
        @DisplayName("Limite de quantidade por item (max = 10): ajusta ao limite e so recusa quando ja esta nele")
        void quantityPerItemLimitBoundaries(int inCart, int requested, int expected) {
            available(V7, "10.00", 1_000);
            simulateSave(inCart == 0 ? null : item(V7, inCart, "10.00"), inCart == 0 ? 0 : 1);

            if (expected >= 0) {
                assertThat(service.addItem(USER, new AddCartItemRequest(V7, requested)).quantity())
                        .isEqualTo(expected);
            } else {
                assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest(V7, requested)))
                        .isInstanceOf(VioletedRule.class)
                        .hasMessage("Quantity per item cannot exceed 10");
            }
        }

        /**
         * Valor-limite do estoque (5), sempre abaixo do maximo por item para isolar a regra. A soma que passa do
         * estoque e ajustada a ele; so recusa quando o item ja tem todo o estoque. {@code esperado = -1} indica recusa.
         */
        @ParameterizedTest(name = "[{index}] estoque=5, no carrinho={0} + pedido={1} -> quantidade={2}")
        @CsvSource({
                "0, 5, 5",      // pedido = estoque
                "0, 6, 5",      // pedido = estoque + 1: ajustado
                "3, 2, 5",      // soma = estoque
                "3, 3, 5",      // soma = estoque + 1: ajustada
                "4, 1, 5",      // estoque - 1 no carrinho: cabe a ultima unidade
                "5, 1, -1",     // item ja com todo o estoque: recusa
                "6, 1, -1"      // estoque caiu abaixo do que esta no carrinho: recusa
        })
        @DisplayName("Quantidade somada e ajustada ao estoque e so recusa quando nao cabe mais nenhuma unidade")
        void stockBoundaries(int inCart, int requested, int expected) {
            available(V7, "10.00", 5);
            simulateSave(inCart == 0 ? null : item(V7, inCart, "10.00"), inCart == 0 ? 0 : 1);

            if (expected >= 0) {
                assertThat(service.addItem(USER, new AddCartItemRequest(V7, requested)).quantity())
                        .isEqualTo(expected);
            } else {
                assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest(V7, requested)))
                        .isInstanceOf(VioletedRule.class)
                        .hasMessage("Insufficient stock: only 5 units available");
            }
        }

        @Test
        @DisplayName("Estoque zerado recusa qualquer quantidade")
        void zeroStockRejectsAnyQuantity() {
            available(V7, "10.00", 0);
            simulateSave(null, 0);

            assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest(V7, 1)))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage("Insufficient stock: only 0 units available");
        }

        @Test
        @DisplayName("Quando os dois limites estouram, a quantidade e ajustada ao menor deles (estoque 5 < max 10)")
        void quantityIsAdjustedToTheSmallerLimit() {
            available(V7, "10.00", 5);
            simulateSave(null, 0);

            assertThat(service.addItem(USER, new AddCartItemRequest(V7, 11)).quantity()).isEqualTo(5);
        }

        /** Item ja no limite: a mensagem e a do limite que impede a adicao (o menor; empate = limite por item). */
        @ParameterizedTest(name = "[{index}] estoque={0}, no carrinho={1} -> \"{2}\"")
        @CsvSource(delimiter = '|', value = {
                "5   | 5  | Insufficient stock: only 5 units available",   // estoque < max
                "10  | 10 | Quantity per item cannot exceed 10",          // estoque = max (empate)
                "11  | 10 | Quantity per item cannot exceed 10",          // estoque = max + 1
                "100 | 10 | Quantity per item cannot exceed 10"           // estoque folgado
        })
        @DisplayName("Item ja no limite: a mensagem indica o limite que impede a adicao")
        void rejectionMessageNamesTheBindingLimit(int stock, int inCart, String message) {
            available(V7, "10.00", stock);
            simulateSave(item(V7, inCart, "10.00"), 1);

            assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest(V7, 1)))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage(message);
        }

        @Test
        @DisplayName("Quantidade ajustada: grava o limite, mantem added_at e renova o snapshot")
        void adjustedQuantityIsSavedWithRefreshedSnapshot() {
            available(V7, "12.00", 1_000);
            simulateSave(item(V7, 8, "10.00"), 1);

            CartItemResponse response = service.addItem(USER, new AddCartItemRequest(V7, 5));

            assertThat(response.quantity()).isEqualTo(10);
            assertThat(response.unitPrice()).isEqualByComparingTo("12.00");
            assertThat(response.addedAt()).isEqualTo(ADDED);
            assertThat(response.updatedAt()).isEqualTo(NOW);
            CartItem saved = savedItem(item(V7, 8, "10.00"), 1);
            assertThat(saved.quantity()).isEqualTo(10);
            assertThat(saved.unitPrice()).isEqualByComparingTo("12.00");
            assertThat(saved.addedAt()).isEqualTo(ADDED);
        }

        /** A soma carrinho + pedido nao pode estourar int e virar quantidade negativa. */
        @ParameterizedTest(name = "[{index}] no carrinho={0} + pedido=Integer.MAX_VALUE -> quantidade=10")
        @CsvSource({"0", "1", "9"})
        @DisplayName("Pedido de Integer.MAX_VALUE e ajustado ao limite sem estouro de inteiro")
        void hugeQuantityDoesNotOverflow(int inCart) {
            available(V7, "10.00", 1_000);
            simulateSave(inCart == 0 ? null : item(V7, inCart, "10.00"), inCart == 0 ? 0 : 1);

            assertThat(service.addItem(USER, new AddCartItemRequest(V7, Integer.MAX_VALUE)).quantity())
                    .isEqualTo(10);
        }

        /** Valor-limite de itens distintos (3). O limite so vale para variantes que ainda nao estao no carrinho. */
        @ParameterizedTest(name = "[{index}] itens distintos={0}, variante ja no carrinho={1} -> aceito={2}")
        @CsvSource({
                "0, false, true",   // carrinho vazio
                "2, false, true",   // limite - 1: o novo item ocupa a ultima vaga
                "3, false, false",  // no limite: nao cabe item novo
                "4, false, false",  // acima do limite (ex.: limite reduzido na configuracao)
                "3, true,  true"    // no limite, mas a variante ja esta no carrinho: so soma
        })
        @DisplayName("Limite de itens distintos no carrinho (max = 3)")
        void distinctItemsLimitBoundaries(long distinctItems, boolean alreadyInCart, boolean accepted) {
            available(V7, "10.00", 100);
            simulateSave(alreadyInCart ? item(V7, 1, "10.00") : null, distinctItems);

            if (accepted) {
                assertThatCode(() -> service.addItem(USER, new AddCartItemRequest(V7, 1))).doesNotThrowAnyException();
            } else {
                assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest(V7, 1)))
                        .isInstanceOf(VioletedRule.class)
                        .hasMessage("Cart cannot have more than 3 different items");
            }
        }

        @Test
        @DisplayName("Produto inexistente/inativo: 404 e nada e gravado")
        void missingProductIsRejected() {
            unavailable(V7);

            assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest(V7, 1)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product not found");
            verifyNoInteractions(cartRepository);
        }

        @Test
        @DisplayName("Id que nao e UUID: 404 sem consultar o modulo product nem gravar")
        void nonUuidIdIsNotFound() {
            assertThatThrownBy(() -> service.addItem(USER, new AddCartItemRequest("abc-123", 1)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product not found");
            verifyNoInteractions(productManagement, cartRepository);
        }

        @Test
        @DisplayName("O construtor de producao usa o relogio do sistema (UTC)")
        void productionConstructorUsesSystemClock() {
            CartService production = new CartService(cartRepository, productManagement, new CartMapper(),
                    new CartProperties(MAX_QUANTITY, MAX_DISTINCT, "cart:"));
            available(V7, "10.00", 5);
            simulateSave(null, 0);
            Instant before = Instant.now();

            CartItemResponse response = production.addItem(USER, new AddCartItemRequest(V7, 1));

            assertThat(response.addedAt()).isBetween(before, Instant.now());
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("getCart: consultar o carrinho")
    class GetCart {

        @Test
        @DisplayName("Carrinho vazio: totais zerados e sem consultar o modulo product")
        void emptyCart() {
            when(cartRepository.findAll(USER)).thenReturn(List.of());

            CartResponse cart = service.getCart(USER);

            assertThat(cart.items()).isEmpty();
            assertThat(cart.removedItems()).isEmpty();
            assertThat(cart.totalItems()).isZero();
            assertThat(cart.totalQuantity()).isZero();
            assertThat(cart.totalPrice()).isEqualByComparingTo("0");
            verifyNoInteractions(productManagement);
            verify(cartRepository, never()).removeAll(any(), anyCollection());
        }

        @Test
        @DisplayName("Reconciliacao: status por item, totais so dos compraveis e remocao dos indisponiveis")
        void reconcilesEveryItemClass() {
            when(cartRepository.findAll(USER)).thenReturn(List.of(
                    item(V1, 2, "10.00"),   // disponivel, preco igual          -> AVAILABLE
                    item(V2, 1, "20.00"),   // disponivel, preco mudou          -> PRICE_CHANGED
                    item(V3, 4, "5.00"),    // disponivel, estoque insuficiente -> INSUFFICIENT_STOCK
                    item(V4, 1, "8.00")));  // indisponivel                     -> removido
            availableInBatch(List.of(V1, V2, V3, V4),
                    product(V1, "10.00", 10), product(V2, "25.00", 10), product(V3, "5.00", 2));

            CartResponse cart = service.getCart(USER);

            assertThat(cart.items()).extracting(CartItemResponse::productVariantId, CartItemResponse::status)
                    .containsExactly(
                            tuple(V1, CartItemStatus.AVAILABLE),
                            tuple(V2, CartItemStatus.PRICE_CHANGED),
                            tuple(V3, CartItemStatus.INSUFFICIENT_STOCK));
            CartItemResponse changed = cart.items().get(1);
            assertThat(changed.unitPrice()).isEqualByComparingTo("25.00");
            assertThat(changed.previousUnitPrice()).isEqualByComparingTo("20.00");
            // Totais: V1 (2 x 10,00) + V2 (1 x 25,00); o item V3 fica de fora.
            assertThat(cart.totalQuantity()).isEqualTo(3);
            assertThat(cart.totalPrice()).isEqualByComparingTo("45.00");
            assertThat(cart.totalItems()).isEqualTo(3);
            assertThat(cart.removedItems()).singleElement().satisfies(removed -> {
                assertThat(removed.productVariantId()).isEqualTo(V4);
                assertThat(removed.reason()).isEqualTo(RemovalReason.PRODUCT_UNAVAILABLE);
            });
            verify(cartRepository).removeAll(USER, List.of(V4));
        }

        @Test
        @DisplayName("Todos os itens disponiveis: nada e removido do Redis")
        void allAvailableRemovesNothing() {
            when(cartRepository.findAll(USER)).thenReturn(List.of(item(V1, 1, "10.00"), item(V2, 2, "5.00")));
            availableInBatch(List.of(V1, V2), product(V1, "10.00", 5), product(V2, "5.00", 5));

            CartResponse cart = service.getCart(USER);

            assertThat(cart.removedItems()).isEmpty();
            assertThat(cart.totalPrice()).isEqualByComparingTo("20.00");
            verify(cartRepository, never()).removeAll(any(), anyCollection());
        }

        @Test
        @DisplayName("Nenhum produto disponivel: carrinho vazio e todos removidos de uma vez")
        void allUnavailableAreRemoved() {
            when(cartRepository.findAll(USER)).thenReturn(List.of(item(V1, 1, "10.00"), item("legacy-id", 2, "5.00")));
            availableInBatch(List.of(V1)); // "legacy-id" nao e UUID: nem chega a ser consultado

            CartResponse cart = service.getCart(USER);

            assertThat(cart.items()).isEmpty();
            assertThat(cart.totalPrice()).isEqualByComparingTo("0");
            assertThat(cart.removedItems()).extracting(r -> r.productVariantId()).containsExactly(V1, "legacy-id");
            verify(cartRepository).removeAll(USER, List.of(V1, "legacy-id"));
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("updateItem: definir a quantidade final")
    class UpdateItem {

        @Test
        @DisplayName("Substitui a quantidade (nao soma), aceita o preco atual e mantem added_at")
        void replacesQuantityAndAcceptsCurrentPrice() {
            when(cartRepository.exists(USER, V7)).thenReturn(true);
            available(V7, "59.90", 10);
            simulateSave(item(V7, 4, "49.90"), 1);

            Optional<CartItemResponse> response = service.updateItem(USER, V7, new UpdateCartItemRequest(1));

            assertThat(response).get().satisfies(updated -> {
                assertThat(updated.quantity()).isEqualTo(1);
                assertThat(updated.unitPrice()).isEqualByComparingTo("59.90");
                assertThat(updated.status()).isEqualTo(CartItemStatus.AVAILABLE);
                assertThat(updated.previousUnitPrice()).isNull();
                assertThat(updated.addedAt()).isEqualTo(ADDED);
                assertThat(updated.updatedAt()).isEqualTo(NOW);
            });
            verify(cartRepository).save(eq(USER), eq(V7), any());
        }

        @Test
        @DisplayName("Quantidade 0 remove o item sem consultar o modulo product")
        void zeroRemovesTheItem() {
            when(cartRepository.remove(USER, V7)).thenReturn(true);

            Optional<CartItemResponse> response = service.updateItem(USER, V7, new UpdateCartItemRequest(0));

            assertThat(response).isEmpty();
            verify(cartRepository).remove(USER, V7);
            verifyNoInteractions(productManagement);
        }

        @Test
        @DisplayName("Quantidade 0 para item que nao esta no carrinho: 404")
        void zeroForItemNotInCart() {
            when(cartRepository.remove(USER, V7)).thenReturn(false);

            assertThatThrownBy(() -> service.updateItem(USER, V7, new UpdateCartItemRequest(0)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product is not in the cart");
        }

        @Test
        @DisplayName("Item fora do carrinho: 404 sem consultar o modulo product")
        void itemNotInCart() {
            when(cartRepository.exists(USER, V7)).thenReturn(false);

            assertThatThrownBy(() -> service.updateItem(USER, V7, new UpdateCartItemRequest(2)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product is not in the cart");
            verifyNoInteractions(productManagement);
            verify(cartRepository, never()).save(any(), anyString(), any());
        }

        @Test
        @DisplayName("Produto ficou indisponivel: o item e removido e responde 404")
        void missingProductIsRemoved() {
            when(cartRepository.exists(USER, V7)).thenReturn(true);
            unavailable(V7);

            assertThatThrownBy(() -> service.updateItem(USER, V7, new UpdateCartItemRequest(2)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product is no longer available and was removed from the cart");
            verify(cartRepository).remove(USER, V7);
            verify(cartRepository, never()).save(any(), anyString(), any());
        }

        @ParameterizedTest(name = "[{index}] estoque={0}, quantidade={1} -> aceito={2}")
        @CsvSource({
                "5,   5,  true",                 // quantidade = estoque
                "5,   6,  false",                // estoque + 1
                "100, 10, true",                 // quantidade = limite por item
                "100, 11, false"                 // limite por item + 1
        })
        @DisplayName("Valores-limite de estoque e do maximo por item na atualizacao")
        void updateBoundaries(int stock, int quantity, boolean accepted) {
            when(cartRepository.exists(USER, V7)).thenReturn(true);
            available(V7, "10.00", stock);
            simulateSave(item(V7, 1, "10.00"), 1);

            if (accepted) {
                assertThat(service.updateItem(USER, V7, new UpdateCartItemRequest(quantity)))
                        .get().extracting(CartItemResponse::quantity).isEqualTo(quantity);
            } else {
                assertThatThrownBy(() -> service.updateItem(USER, V7, new UpdateCartItemRequest(quantity)))
                        .isInstanceOf(VioletedRule.class);
            }
        }

        @Test
        @DisplayName("Atualizar item com o carrinho no limite de itens distintos e permitido (nao cria item novo)")
        void distinctLimitDoesNotApplyToUpdate() {
            when(cartRepository.exists(USER, V7)).thenReturn(true);
            available(V7, "10.00", 10);
            simulateSave(item(V7, 1, "10.00"), MAX_DISTINCT);

            assertThat(service.updateItem(USER, V7, new UpdateCartItemRequest(2))).isPresent();
        }

        @Test
        @DisplayName("Item removido por outra requisicao durante a consulta ao produto: 404")
        void itemRemovedConcurrently() {
            when(cartRepository.exists(USER, V7)).thenReturn(true);
            available(V7, "10.00", 10);
            simulateSave(null, 0);

            assertThatThrownBy(() -> service.updateItem(USER, V7, new UpdateCartItemRequest(2)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product is not in the cart");
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("removeItem e clear")
    class RemoveAndClear {

        @Test
        @DisplayName("Item existente e removido")
        void removesExistingItem() {
            when(cartRepository.remove(USER, V7)).thenReturn(true);

            assertThatCode(() -> service.removeItem(USER, V7)).doesNotThrowAnyException();
            verify(cartRepository).remove(USER, V7);
        }

        @Test
        @DisplayName("Remover item que nao esta no carrinho: 404")
        void removeItemNotInCart() {
            when(cartRepository.remove(USER, V7)).thenReturn(false);

            assertThatThrownBy(() -> service.removeItem(USER, V7))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product is not in the cart");
        }

        @Test
        @DisplayName("Limpar o carrinho apaga a chave do usuario sem consultar o modulo product")
        void clearCart() {
            service.clear(USER);

            verify(cartRepository).clear(USER);
            verifyNoInteractions(productManagement);
        }
    }

    // ------------------------------------------------------------------------------------------- helpers

    private void available(String id, String price, int stock) {
        when(productManagement.findAvailableVariation(UUID.fromString(id)))
                .thenReturn(Optional.of(product(id, price, stock)));
    }

    /** Stub da consulta em lote do getCart: devolve so as variacoes informadas como disponiveis. */
    private void availableInBatch(List<String> consultedIds, ProductVariationDetails... availableProducts) {
        Map<UUID, ProductVariationDetails> result = new HashMap<>();
        for (ProductVariationDetails product : availableProducts) {
            result.put(product.id(), product);
        }
        when(productManagement.findAvailableVariations(consultedIds.stream().map(UUID::fromString).toList()))
                .thenReturn(result);
    }

    private void unavailable(String id) {
        when(productManagement.findAvailableVariation(UUID.fromString(id))).thenReturn(Optional.empty());
    }

    /** Faz o mock do repositorio executar a alteracao sobre o estado informado, como o Redis faria. */
    private void simulateSave(CartItem current, long itemCount) {
        when(cartRepository.save(eq(USER), anyString(), any())).thenAnswer(invocation -> {
            ItemChange change = invocation.getArgument(2);
            return change.apply(current, itemCount);
        });
    }

    /** Reaplica a alteracao capturada sobre o estado informado para inspecionar o que seria gravado. */
    private CartItem savedItem(CartItem current, long itemCount) {
        ArgumentCaptor<ItemChange> change = ArgumentCaptor.forClass(ItemChange.class);
        verify(cartRepository).save(eq(USER), anyString(), change.capture());
        return change.getValue().apply(current, itemCount);
    }

    private static String variant(int number) {
        return "00000000-0000-0000-0000-%012d".formatted(number);
    }

    private static ProductVariationDetails product(String id, String price, int stock) {
        return new ProductVariationDetails(UUID.fromString(id), PRODUCT_ID, STORE_ID, new BigDecimal(price), stock,
                "SKU-1", "azul", "M");
    }

    private static CartItem item(String id, int quantity, String price) {
        return new CartItem(id, PRODUCT_ID.toString(), STORE_ID.toString(), quantity, new BigDecimal(price), "SKU-1",
                "azul", "M", ADDED, ADDED);
    }
}
