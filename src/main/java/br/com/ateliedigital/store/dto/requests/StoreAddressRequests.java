package br.com.ateliedigital.store.dto.requests;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public class StoreAddressRequests {

    public record AddressRequest(
            @Size(max = 255)
            String street,

            @NotBlank(message = "O número é obrigatório")
            @Size(max = 20)
            String number,

            @Size(max = 255)
            String neighborhood,

            @Size(max = 100)
            String city,

            @Size(min = 2, max = 2, message = "O estado deve ter exatamente 2 caracteres (ex: RN)")
            String state,

            @NotBlank(message = "O CEP é obrigatório")
            @Pattern(regexp = "^\\d{5}-?\\d{3}$", message = "CEP em formato inválido. Use 00000-000")
            @JsonProperty("zip_code")
            @JsonAlias("zipCode")
            String zipCode,

            @Size(max = 255)
            String complement
    ) {}

    @Schema(
            description = "Campos parciais do endereço; os omitidos permanecem iguais.",
            example = "{\"complement\":\"Sala 1\"}"
    )
    public record AddressUpdateRequest(
            @Schema(example = "Praça da Sé")
            @Size(max = 255) String street,
            @Schema(example = "100")
            @Size(max = 20) String number,
            @Schema(example = "Sé")
            @Size(max = 255) String neighborhood,
            @Schema(example = "São Paulo")
            @Size(max = 100) String city,
            @Schema(example = "SP")
            @Size(min = 2, max = 2) String state,
            @JsonProperty("zip_code")
            @JsonAlias("zipCode")
            @Schema(example = "01001-000")
            @Pattern(regexp = "^\\d{5}-?\\d{3}$") String zipCode,
            @Schema(example = "Sala 1")
            @Size(max = 255) String complement
    ) {}

}
