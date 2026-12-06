package br.com.ateliedigital.review.dto;

/** Resumo das avaliacoes de um produto gerado pela IA ({@code product_id}, {@code summary}). */
public record ReviewSummaryResponse(Long productId, String summary) { }
