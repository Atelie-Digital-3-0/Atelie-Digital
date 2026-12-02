package br.com.ateliedigital.product.favorite.controller;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.product.favorite.dto.FavoriteResponses;
import br.com.ateliedigital.product.favorite.service.FavoriteService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;
    private final AccountManagement accountManagement;

    public FavoriteController(
            FavoriteService favoriteService,
            AccountManagement accountManagement
    ) {
        this.favoriteService = favoriteService;
        this.accountManagement = accountManagement;
    }

    @PostMapping("/{productId}")
    @Operation(summary = "Adicionar produto aos favoritos")
    public ResponseEntity<FavoriteResponses.FavoriteResponse> addFavorite(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId
    ) {
        UUID userId = accountManagement.resolveAccountId(authentication);
        FavoriteResponses.FavoriteResponse response = favoriteService.addFavorite(userId, productId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/{productId}")
    @Operation(summary = "Remover produto dos favoritos")
    public ResponseEntity<Void> removeFavorite(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId
    ) {
        UUID userId = accountManagement.resolveAccountId(authentication);
        favoriteService.removeFavorite(userId, productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping({"", "/"})
    @Operation(summary = "Listar favoritos do usuario autenticado")
    public ResponseEntity<FavoriteResponses.FavoriteListResponse> listFavorites(
            JwtAuthenticationToken authentication
    ) {
        UUID userId = accountManagement.resolveAccountId(authentication);
        return ResponseEntity.ok(favoriteService.listFavorites(userId));
    }
}
