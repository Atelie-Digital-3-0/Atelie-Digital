package br.com.ateliedigital.review.dto;

import java.util.UUID;

/** Resumo das avaliacoes de um produto gerado pela IA ({@code product_id}, {@code summary}). */
public record ReviewSummaryResponse(UUID productId, String summary) { }
