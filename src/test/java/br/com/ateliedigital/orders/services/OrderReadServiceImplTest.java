package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.Payment;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Testes unitarios de {@link OrderReadServiceImpl} (repositorios mockados, sem banco): complementam o
 * {@code OrderReadServiceTest} com o rateio da taxa da AbacatePay, a escolha do pagamento mais recente, a validacao
 * do tamanho da pagina e a leitura dos snapshots de endereco.
 * <p>
 * Tecnicas: <b>valores-limite</b> do tamanho da pagina (0, 1, 100, 101) e do rateio (produtos do checkout = 0;
 * arredondamento para baixo) e <b>tabela de decisao</b> da taxa (sem pagamento / taxa real ausente / taxa real
 * presente).
 */
class OrderReadServiceImplTest {
    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID SELLER = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID STORE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID CHECKOUT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final String ORIGIN = """
            {"postalCode":"59900000","street":"Rua Principal","number":"10","neighborhood":"Centro",
             "city":"Pau dos Ferros","state":"RN"}""";
    private static final String DESTINATION = """
            {"postalCode":"59000000","street":"Av. Brasil","number":"100","neighborhood":"Centro",
             "city":"Natal","state":"RN"}""";

    private OrderRepository orders;
    private StoreOwnership ownership;
    private AccountRepository accounts;
    private PaymentRepository payments;
    private OrderReadServiceImpl service;
    private Order order;
    private Checkout checkout;

    @BeforeEach
    void setUp() {
        orders = mock(OrderRepository.class);
        ownership = mock(StoreOwnership.class);
        accounts = mock(AccountRepository.class);
        payments = mock(PaymentRepository.class);
        service = new OrderReadServiceImpl(orders, ownership, accounts, payments);
        when(ownership.ownedStoreId(SELLER)).thenReturn(STORE);
        checkout = mock(Checkout.class);
        when(checkout.id()).thenReturn(CHECKOUT_ID);
        when(checkout.customerId()).thenReturn(CUSTOMER);
        when(checkout.productsAmount()).thenReturn(10_000L);
        order = mock(Order.class);
        when(order.id()).thenReturn(ORDER_ID);
        when(order.checkout()).thenReturn(checkout);
        when(order.storeId()).thenReturn(STORE);
        when(order.status()).thenReturn(OrderStatus.PAID);
        when(order.productsAmount()).thenReturn(3_333L);
        when(order.shippingAmount()).thenReturn(2_500L);
        when(order.totalAmount()).thenReturn(5_833L);
        when(order.commissionAmount()).thenReturn(333L);
        when(order.originSnapshot()).thenReturn(ORIGIN);
        when(order.deliveryAddressSnapshot()).thenReturn(DESTINATION);
    }

    private Payment payment(int attempt, long expectedFee, Long actualFee) {
        Payment payment = mock(Payment.class);
        when(payment.attemptNumber()).thenReturn(attempt);
        when(payment.expectedFee()).thenReturn(expectedFee);
        when(payment.actualFee()).thenReturn(actualFee);
        when(payment.checkout()).thenReturn(checkout);
        return payment;
    }

    private static Account account(String first, String last) {
        Account account = new Account();
        account.setId(CUSTOMER);
        account.setFirstName(first);
        account.setLastName(last);
        return account;
    }

    @Nested
    @DisplayName("Taxa da AbacatePay rateada por pedido")
    class Fee {
        @Test
        @DisplayName("sem pagamento: taxa 0 estimada")
        void withoutPayment() {
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));
            when(payments.findByCheckoutId(CHECKOUT_ID)).thenReturn(List.of());

            var view = service.customerOrder(CUSTOMER, ORDER_ID);

            assertThat(view.abacatePayFeeAmount()).isZero();
            assertThat(view.abacatePayFeeEstimated()).isTrue();
        }

        @Test
        @DisplayName("taxa real ausente: usa a esperada (80) rateada pela fracao de produtos, arredondando para baixo")
        void expectedFeeIsProratedAndEstimated() {
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));
            List<Payment> found = List.of(payment(1, 80, null));
            when(payments.findByCheckoutId(CHECKOUT_ID)).thenReturn(found);

            var view = service.customerOrder(CUSTOMER, ORDER_ID);

            // 80 * 3333 / 10000 = 26,664 -> 26
            assertThat(view.abacatePayFeeAmount()).isEqualTo(26);
            assertThat(view.abacatePayFeeEstimated()).isTrue();
        }

        @Test
        @DisplayName("taxa real presente: usa a real do pagamento mais recente e nao e estimada")
        void actualFeeOfLatestAttempt() {
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));
            List<Payment> found = List.of(payment(2, 80, 120L), payment(1, 80, 999L));
            when(payments.findByCheckoutId(CHECKOUT_ID)).thenReturn(found);

            var view = service.customerOrder(CUSTOMER, ORDER_ID);

            // 120 * 3333 / 10000 = 39,996 -> 39
            assertThat(view.abacatePayFeeAmount()).isEqualTo(39);
            assertThat(view.abacatePayFeeEstimated()).isFalse();
        }

        @Test
        @DisplayName("checkout sem valor de produtos: taxa rateada 0 (evita divisao por zero)")
        void zeroCheckoutProducts() {
            when(checkout.productsAmount()).thenReturn(0L);
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));
            List<Payment> found = List.of(payment(1, 80, 80L));
            when(payments.findByCheckoutId(CHECKOUT_ID)).thenReturn(found);

            assertThat(service.customerOrder(CUSTOMER, ORDER_ID).abacatePayFeeAmount()).isZero();
        }

        @Test
        @DisplayName("pedido unico do checkout recebe a taxa inteira")
        void singleOrderGetsWholeFee() {
            when(order.productsAmount()).thenReturn(10_000L);
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));
            List<Payment> found = List.of(payment(1, 80, 85L));
            when(payments.findByCheckoutId(CHECKOUT_ID)).thenReturn(found);

            assertThat(service.customerOrder(CUSTOMER, ORDER_ID).abacatePayFeeAmount()).isEqualTo(85);
        }

        @Test
        @DisplayName("servico montado sem repositorio de pagamentos: taxa 0 estimada")
        void withoutPaymentRepository() {
            var legacy = new OrderReadServiceImpl(orders, ownership, accounts);
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));

            var view = legacy.customerOrder(CUSTOMER, ORDER_ID);

            assertThat(view.abacatePayFeeAmount()).isZero();
            assertThat(view.abacatePayFeeEstimated()).isTrue();
        }
    }

    @Nested
    @DisplayName("Listagens paginadas")
    class Pages {
        @ParameterizedTest(name = "tamanho {0} valido")
        @ValueSource(ints = {1, 100})
        void pageSizeBoundariesAccepted(int size) {
            Pageable pageable = PageRequest.of(0, size);
            when(orders.findByCheckoutCustomerId(CUSTOMER, pageable)).thenReturn(new PageImpl<>(List.of(), pageable, 0));

            assertThat(service.customerOrders(CUSTOMER, pageable)).isEmpty();
        }

        @ParameterizedTest(name = "tamanho {0} invalido")
        @ValueSource(ints = {0, 101})
        void pageSizeOutOfRange(int size) {
            Pageable pageable = mock(Pageable.class);
            when(pageable.getPageSize()).thenReturn(size);

            assertThatThrownBy(() -> service.customerOrders(CUSTOMER, pageable))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid page size");
            assertThatThrownBy(() -> service.sellerOrders(SELLER, OrderStatus.PAID, pageable))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(orders);
        }

        @Test
        @DisplayName("pageable nulo -> IllegalArgumentException")
        void nullPageable() {
            assertThatThrownBy(() -> service.customerOrders(CUSTOMER, null)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("cliente: nome da conta e pagamento mais recente de cada checkout da pagina")
        void customerPageWithLatestPayment() {
            Pageable pageable = PageRequest.of(0, 20);
            when(accounts.findById(CUSTOMER)).thenReturn(Optional.of(account("Maria", "Silva")));
            when(orders.findByCheckoutCustomerId(CUSTOMER, pageable)).thenReturn(new PageImpl<>(List.of(order), pageable, 1));
            List<Payment> found = List.of(payment(1, 80, null), payment(3, 80, 100L), payment(2, 80, null));
            when(payments.findByCheckoutIdIn(List.of(CHECKOUT_ID))).thenReturn(found);

            var view = service.customerOrders(CUSTOMER, pageable).getContent().getFirst();

            assertThat(view.customerName()).isEqualTo("Maria Silva");
            assertThat(view.abacatePayFeeAmount()).isEqualTo(33);
            assertThat(view.abacatePayFeeEstimated()).isFalse();
            assertThat(view).extracting("id", "checkoutId", "storeId", "status", "productsAmount", "shippingAmount",
                            "totalAmount", "commissionAmount")
                    .containsExactly(ORDER_ID, CHECKOUT_ID, STORE, OrderStatus.PAID, 3_333L, 2_500L, 5_833L, 333L);
        }

        @Test
        @DisplayName("cliente sem conta local: nome nulo; pagina vazia nao consulta pagamentos")
        void customerWithoutAccountAndEmptyPage() {
            Pageable pageable = PageRequest.of(0, 20);
            when(accounts.findById(CUSTOMER)).thenReturn(Optional.empty());
            when(orders.findByCheckoutCustomerId(CUSTOMER, pageable)).thenReturn(new PageImpl<>(List.of(), pageable, 0));

            assertThat(service.customerOrders(CUSTOMER, pageable).getContent()).isEmpty();
            verify(payments, never()).findByCheckoutIdIn(anyList());
        }

        @Test
        @DisplayName("vendedor sem filtro usa a consulta por loja e nome sem sobrenome e aparado")
        void sellerWithoutFilter() {
            Pageable pageable = PageRequest.of(0, 20);
            when(orders.findByStoreId(STORE, pageable)).thenReturn(new PageImpl<>(List.of(order), pageable, 1));
            when(accounts.findAllById(List.of(CUSTOMER))).thenReturn(List.of(account("Ana", "")));
            when(payments.findByCheckoutIdIn(List.of(CHECKOUT_ID))).thenReturn(List.of());

            var view = service.sellerOrders(SELLER, pageable).getContent().getFirst();

            assertThat(view.customerName()).isEqualTo("Ana");
            assertThat(view.abacatePayFeeEstimated()).isTrue();
            verify(orders, never()).findByStoreIdAndStatus(any(), any(), any());
        }
    }

    @Nested
    @DisplayName("Consultas unitarias e enderecos")
    class Single {
        @Test
        @DisplayName("vendedor le o pedido da propria loja com o nome do cliente")
        void sellerOrder() {
            when(orders.findByIdAndStoreId(ORDER_ID, STORE)).thenReturn(Optional.of(order));
            when(accounts.findById(CUSTOMER)).thenReturn(Optional.of(account("Maria", "Silva")));
            when(payments.findByCheckoutId(CHECKOUT_ID)).thenReturn(List.of());

            assertThat(service.sellerOrder(SELLER, ORDER_ID).customerName()).isEqualTo("Maria Silva");
        }

        @Test
        @DisplayName("cliente e vendedor leem origem e destino dos snapshots do pedido")
        void addresses() {
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));
            when(orders.findByIdAndStoreId(ORDER_ID, STORE)).thenReturn(Optional.of(order));

            var customerView = service.customerAddresses(CUSTOMER, ORDER_ID);
            var sellerView = service.sellerAddresses(SELLER, ORDER_ID);

            assertThat(customerView).isEqualTo(sellerView);
            assertThat(customerView.origin().city()).isEqualTo("Pau dos Ferros");
            assertThat(customerView.destination().postalCode()).isEqualTo("59000000");
        }

        @ParameterizedTest(name = "snapshot de origem \"{0}\" -> IllegalStateException")
        @CsvSource(delimiter = '|', value = {"{\"postalCode\":", "nao-e-json"})
        void invalidSnapshot(String snapshot) {
            when(order.originSnapshot()).thenReturn(snapshot);
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> service.customerAddresses(CUSTOMER, ORDER_ID))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Invalid address snapshot");
        }

        @Test
        @DisplayName("pedido de outro cliente/loja -> 404 nas consultas de endereco")
        void addressesNotFound() {
            when(orders.findByIdAndCheckoutCustomerId(ORDER_ID, CUSTOMER)).thenReturn(Optional.empty());
            when(orders.findByIdAndStoreId(ORDER_ID, STORE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.customerAddresses(CUSTOMER, ORDER_ID)).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.sellerAddresses(SELLER, ORDER_ID)).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.sellerDeliveryAddress(SELLER, ORDER_ID)).isInstanceOf(ResourceNotFoundException.class);
        }
    }
}
