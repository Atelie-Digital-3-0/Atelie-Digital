package br.com.ateliedigital.cart.service;

import br.com.ateliedigital.cart.config.CartProperties;
import br.com.ateliedigital.cart.dto.CartRequests.AddCartItemRequest;
import br.com.ateliedigital.cart.dto.CartRequests.UpdateCartItemRequest;
import br.com.ateliedigital.cart.dto.CartResponses.CartItemResponse;
import br.com.ateliedigital.cart.dto.CartResponses.CartResponse;
import br.com.ateliedigital.cart.dto.CartResponses.RemovalReason;
import br.com.ateliedigital.cart.dto.CartResponses.RemovedCartItem;
import br.com.ateliedigital.cart.mapper.CartMapper;
import br.com.ateliedigital.cart.model.CartItem;
import br.com.ateliedigital.cart.repository.CartRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.product.ProductManagement;
import br.com.ateliedigital.product.ProductVariationDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Regras do carrinho. Toda alteracao e validada contra o modulo product, chamado diretamente via
 * {@link ProductManagement} (variacao/produto ativos, loja ativa, estoque), e contra os limites de
 * {@link CartProperties}; a leitura reconcilia o carrinho com os dados atuais dos produtos.
 */
@Service
public class CartService {
    private static final Logger log = LoggerFactory.getLogger(CartService.class);

    private final CartRepository cartRepository;
    private final ProductManagement productManagement;
    private final CartMapper mapper;
    private final CartProperties properties;
    private final Clock clock;

    @Autowired
    public CartService(CartRepository cartRepository, ProductManagement productManagement, CartMapper mapper,
                       CartProperties properties) {
        this(cartRepository, productManagement, mapper, properties, Clock.systemUTC());
    }

    CartService(CartRepository cartRepository, ProductManagement productManagement, CartMapper mapper,
                CartProperties properties, Clock clock) {
        this.cartRepository = cartRepository;
        this.productManagement = productManagement;
        this.mapper = mapper;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Carrinho conferido com os produtos: precos e estoque atuais, status por item e totais dos itens compraveis.
     * Itens cujo produto deixou de existir ou foi desativado sao removidos do Redis e listados em
     * {@code removed_items}.
     */
    public CartResponse getCart(UUID userId) {
        List<CartItem> items = cartRepository.findAll(userId);
        if (items.isEmpty()) {
            return mapper.toCart(List.of(), List.of());
        }
        Map<UUID, ProductVariationDetails> products = productManagement.findAvailableVariations(
                items.stream().map(item -> parse(item.productVariantId())).flatMap(Optional::stream).toList());

        List<CartItemResponse> responses = new ArrayList<>();
        List<RemovedCartItem> removed = new ArrayList<>();
        for (CartItem item : items) {
            parse(item.productVariantId()).map(products::get).ifPresentOrElse(
                    product -> responses.add(mapper.toResponse(item, product)),
                    () -> removed.add(new RemovedCartItem(item.productVariantId(), RemovalReason.PRODUCT_UNAVAILABLE)));
        }
        if (!removed.isEmpty()) {
            List<String> removedIds = removed.stream().map(RemovedCartItem::productVariantId).toList();
            cartRepository.removeAll(userId, removedIds);
            log.info("Itens indisponiveis removidos do carrinho. userId={} variants={}", userId, removedIds);
        }
        return mapper.toCart(responses, removed);
    }

    /**
     * Adiciona a variante ao carrinho ou soma a quantidade, se ela ja estiver nele. Se a soma passar do limite
     * por item ou do estoque, a quantidade e ajustada ao maximo permitido; so recusa ({@link VioletedRule}) quando
     * nao cabe nenhuma unidade a mais.
     */
    public CartItemResponse addItem(UUID userId, AddCartItemRequest request) {
        String productVariantId = request.productVariantId();
        ProductVariationDetails product = findVariation(productVariantId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        Instant now = clock.instant();

        CartItem saved = cartRepository.save(userId, productVariantId, (current, itemCount) -> {
            if (current == null && itemCount >= properties.maxDistinctItems()) {
                throw new VioletedRule("Cart cannot have more than %d different items"
                        .formatted(properties.maxDistinctItems()));
            }
            int currentQuantity = current == null ? 0 : current.quantity();
            int limit = Math.min(properties.maxQuantityPerItem(), product.stock());
            if (currentQuantity >= limit) {
                throw limitViolation(product);
            }
            // Compara pelo que ainda cabe (limit - currentQuantity) para nao estourar int ao somar.
            int quantity = request.quantity() >= limit - currentQuantity ? limit : currentQuantity + request.quantity();
            return current == null ? CartItem.create(productVariantId, product, quantity, now) : current.refresh(product, quantity, now);
        });
        return mapper.toResponse(saved, product);
    }

    /**
     * Define a quantidade final do item. {@code 0} remove o item.
     *
     * @return o item atualizado, ou vazio quando o item foi removido
     */
    public Optional<CartItemResponse> updateItem(UUID userId, String productVariantId, UpdateCartItemRequest request) {
        if (request.quantity() == 0) {
            removeItem(userId, productVariantId);
            return Optional.empty();
        }
        if (!cartRepository.exists(userId, productVariantId)) {
            throw notInCart();
        }
        ProductVariationDetails product = findVariation(productVariantId).orElseThrow(() -> {
            cartRepository.remove(userId, productVariantId);
            return new ResourceNotFoundException("Product is no longer available and was removed from the cart");
        });
        Instant now = clock.instant();

        CartItem saved = cartRepository.save(userId, productVariantId, (current, itemCount) -> {
            if (current == null) {
                throw notInCart(); // removido por outra requisicao enquanto o produto era consultado
            }
            checkQuantity(request.quantity(), product);
            return current.refresh(product, request.quantity(), now);
        });
        return Optional.of(mapper.toResponse(saved, product));
    }

    public void removeItem(UUID userId, String productVariantId) {
        if (!cartRepository.remove(userId, productVariantId)) {
            throw notInCart();
        }
    }

    public void clear(UUID userId) {
        cartRepository.clear(userId);
    }

    /** Variacao vendavel no modulo product; ids que nao sao UUID nao existem. */
    private Optional<ProductVariationDetails> findVariation(String productVariantId) {
        return parse(productVariantId).flatMap(productManagement::findAvailableVariation);
    }

    private static Optional<UUID> parse(String productVariantId) {
        try {
            return Optional.of(UUID.fromString(productVariantId));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private void checkQuantity(int quantity, ProductVariationDetails product) {
        if (quantity > properties.maxQuantityPerItem()) {
            throw new VioletedRule("Quantity per item cannot exceed %d".formatted(properties.maxQuantityPerItem()));
        }
        if (quantity > product.stock()) {
            throw new VioletedRule("Insufficient stock: only %d units available".formatted(product.stock()));
        }
    }

    /** Erro do limite que impede a adicao: o estoque, quando e ele o menor, senao o limite por item. */
    private VioletedRule limitViolation(ProductVariationDetails product) {
        if (product.stock() < properties.maxQuantityPerItem()) {
            return new VioletedRule("Insufficient stock: only %d units available".formatted(product.stock()));
        }
        return new VioletedRule("Quantity per item cannot exceed %d".formatted(properties.maxQuantityPerItem()));
    }

    private static ResourceNotFoundException notInCart() {
        return new ResourceNotFoundException("Product is not in the cart");
    }
}
