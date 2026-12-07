package br.com.ateliedigital.cart.mapper;

import br.com.ateliedigital.cart.dto.CartResponses.CartItemResponse;
import br.com.ateliedigital.cart.dto.CartResponses.CartItemStatus;
import br.com.ateliedigital.cart.dto.CartResponses.CartResponse;
import br.com.ateliedigital.cart.dto.CartResponses.RemovedCartItem;
import br.com.ateliedigital.cart.model.CartItem;
import br.com.ateliedigital.product.ProductVariationDetails;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Monta as respostas do carrinho cruzando o snapshot gravado ({@link CartItem}) com os dados atuais do modulo product.
 * Escrito a mao (e nao com MapStruct) porque quase todos os campos sao derivados: status, subtotal e totais.
 */
@Component
public class CartMapper {
    private static final int MONEY_SCALE = 2;

    /** Preco, estoque e dados descritivos vem da variacao atual; o snapshot so serve para detectar mudanca de preco. */
    public CartItemResponse toResponse(CartItem item, ProductVariationDetails current) {
        boolean priceChanged = item.unitPrice() == null || item.unitPrice().compareTo(current.price()) != 0;
        CartItemStatus status;
        if (current.stock() < item.quantity()) {
            status = CartItemStatus.INSUFFICIENT_STOCK;
        } else if (priceChanged) {
            status = CartItemStatus.PRICE_CHANGED;
        } else {
            status = CartItemStatus.AVAILABLE;
        }
        return new CartItemResponse(item.productVariantId(), current.productId().toString(),
                current.storeId().toString(), current.sku(), current.color(), current.size(), item.quantity(),
                money(current.price()), priceChanged ? money(item.unitPrice()) : null,
                subtotal(current.price(), item.quantity()),
                current.stock(), status, item.addedAt(), item.updatedAt());
    }

    public CartResponse toCart(List<CartItemResponse> items, List<RemovedCartItem> removedItems) {
        List<CartItemResponse> purchasable = items.stream().filter(item -> item.status().purchasable()).toList();
        int totalQuantity = purchasable.stream().mapToInt(CartItemResponse::quantity).sum();
        BigDecimal totalPrice = purchasable.stream()
                .map(CartItemResponse::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartResponse(items, items.size(), totalQuantity, money(totalPrice), removedItems);
    }

    private static BigDecimal subtotal(BigDecimal unitPrice, int quantity) {
        return unitPrice == null ? money(BigDecimal.ZERO) : money(unitPrice.multiply(BigDecimal.valueOf(quantity)));
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
    }
}
