package br.com.ateliedigital.store.service;

import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.store.dto.responses.StoreAddressResponses.ZipCodeLookupResponse;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreClient;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreResponse;
import br.com.ateliedigital.exceptions.ZipCodeLookupException;
import br.com.ateliedigital.store.model.AddressModel;
import org.springframework.stereotype.Service;

@Service
public class StoreAddressService {
    private final ViaCepStoreClient viaCepClient;

    public StoreAddressService(ViaCepStoreClient viaCepClient) {
        this.viaCepClient = viaCepClient;
    }

    public String validateAndFormatZipCode(String rawZipCode) {
        String digits = normalizeAndValidateZipCode(rawZipCode);

        try {
            ViaCepStoreResponse response = viaCepClient.find(digits);

            if (Boolean.TRUE.equals(response.erro())) {
                throw new VioletedRule("Zip code not found");
            }

        } catch (ZipCodeLookupException exception) {
            // ViaCEP indisponível: aceita o CEP após validar seu formato.
        }

        return formatZipCode(digits);
    }

    public ZipCodeLookupResponse findAddressByZipCode(String rawZipCode) {
        String digits = normalizeAndValidateZipCode(rawZipCode);

        ViaCepStoreResponse response = viaCepClient.find(digits);

        if (Boolean.TRUE.equals(response.erro())) {
            throw new VioletedRule("Zip code not found");
        }

        return new ZipCodeLookupResponse(
                response.cep(),
                response.logradouro(),
                response.bairro(),
                response.localidade(),
                response.uf(),
                response.complemento()
        );
    }

    private String normalizeAndValidateZipCode(String rawZipCode) {
        if (rawZipCode == null) {
            throw new IllegalArgumentException("Zip code cannot be null");
        }

        String digits = rawZipCode.replaceAll("\\D", "");

        if (!digits.matches("\\d{8}")) {
            throw new IllegalArgumentException("Invalid zip code format");
        }

        return digits;
    }

    private String formatZipCode(String digits) {
        return digits.substring(0, 5) + "-" + digits.substring(5);
    }

    public void applyZipCodeLookup(AddressModel address) {
        String digits = normalizeAndValidateZipCode(address.getZipCode());

        address.setZipCode(formatZipCode(digits));

        try {
            ViaCepStoreResponse response = viaCepClient.find(digits);

            if (Boolean.TRUE.equals(response.erro())) {
                throw new VioletedRule("Zip code not found");
            }

            if (response.logradouro() != null) {
                address.setStreet(response.logradouro());
            }
            if (response.bairro() != null) {
                address.setNeighborhood(response.bairro());
            }
            if (response.localidade() != null) {
                address.setCity(response.localidade());
            }
            if (response.uf() != null) {
                address.setState(response.uf());
            }
            if ((address.getComplement() == null || address.getComplement().isBlank())
                    && response.complemento() != null) {
                address.setComplement(response.complemento());
            }
        } catch (ZipCodeLookupException exception) {
            // ViaCEP indisponível: mantém os dados informados no formulário.
        }

        validateAddressDetails(address);
    }

    private void validateAddressDetails(AddressModel address) {
        if (isBlank(address.getStreet())
                || isBlank(address.getNeighborhood())
                || isBlank(address.getCity())
                || isBlank(address.getState())
                || address.getState().length() != 2) {
            throw new VioletedRule(
                    "Address details are required when zip code lookup is unavailable"
            );
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
