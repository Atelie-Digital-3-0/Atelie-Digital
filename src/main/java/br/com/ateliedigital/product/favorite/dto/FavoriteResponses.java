package br.com.ateliedigital.product.favorite.dto;

import java.util.List;
import java.util.UUID;

public final class FavoriteResponses {

    private FavoriteResponses() {
    }

    public record FavoriteResponse(
            UUID id,
            UUID userId,
            UUID productId
    ) {
    }

    public record FavoriteListResponse(
            List<FavoriteResponse> favorites
    ) {
    }
}
