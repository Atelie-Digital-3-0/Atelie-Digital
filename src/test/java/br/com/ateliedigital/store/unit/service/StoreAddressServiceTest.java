package br.com.ateliedigital.store.unit.service;

import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreClient;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreResponse;
import br.com.ateliedigital.exceptions.ZipCodeLookupException;
import br.com.ateliedigital.store.service.StoreAddressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import br.com.ateliedigital.store.dto.responses.StoreAddressResponses.ZipCodeLookupResponse;
import br.com.ateliedigital.store.model.AddressModel;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class StoreAddressServiceTest {
    @Mock
    private ViaCepStoreClient viaCepClient;

    private StoreAddressService addressService;

    @BeforeEach
    void setUp() {
        addressService = new StoreAddressService(viaCepClient);
    }

    @Test
    void shouldReturnFormattedZipCodeWhenZipCodeExists() {
        String result = addressService.validateAndFormatZipCode("59900000");

        assertEquals("59900-000", result);
        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldNormalizeZipCodeBeforeLookup() {
        String result = addressService.validateAndFormatZipCode("59900-000");

        assertEquals("59900-000", result);
        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldAcceptManualAddressWhenZipCodeDoesNotExist() {
        assertEquals("00000-000", addressService.validateAndFormatZipCode("00000000"));
    }

    @Test
    void shouldThrowExceptionWhenZipCodeFormatIsInvalid() {
        assertThrows(
                IllegalArgumentException.class,
                () -> addressService.validateAndFormatZipCode("12345")
        );

        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldThrowExceptionWhenZipCodeIsNull() {
        assertThrows(
                IllegalArgumentException.class,
                () -> addressService.validateAndFormatZipCode(null)
        );

        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldAcceptFormattedZipCodeWhenViaCepIsUnavailable() {
        String result = addressService.validateAndFormatZipCode("59900000");

        assertEquals("59900-000", result);
        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldReturnAddressDetailsWhenZipCodeExists() {
        when(viaCepClient.find("59900000"))
                .thenReturn(new ViaCepStoreResponse(
                        "59900-000",
                        "Rua Principal",
                        "",
                        "Centro",
                        "Pau dos Ferros",
                        "RN",
                        false
                ));

        ZipCodeLookupResponse result =
                addressService.findAddressByZipCode("59900-000");

        assertAll(
                () -> assertEquals("59900-000", result.zipCode()),
                () -> assertEquals("Rua Principal", result.street()),
                () -> assertEquals("Centro", result.neighborhood()),
                () -> assertEquals("Pau dos Ferros", result.city()),
                () -> assertEquals("RN", result.state())
        );

        verify(viaCepClient).find("59900000");
    }

    @Test
    void shouldThrowExceptionWhenAddressLookupZipCodeDoesNotExist() {
        when(viaCepClient.find("00000000"))
                .thenReturn(new ViaCepStoreResponse(
                        null, null, null, null, null, null, true
                ));

        assertThrows(
                VioletedRule.class,
                () -> addressService.findAddressByZipCode("00000000")
        );
    }

    @Test
    void shouldPropagateExceptionWhenViaCepIsUnavailableDuringAddressLookup() {
        when(viaCepClient.find("59900000"))
                .thenThrow(new ZipCodeLookupException("Connection refused"));

        assertThrows(
                ZipCodeLookupException.class,
                () -> addressService.findAddressByZipCode("59900000")
        );
    }

    @Test
    void shouldThrowExceptionWhenAddressLookupZipCodeIsNull() {
        assertThrows(
                IllegalArgumentException.class,
                () -> addressService.findAddressByZipCode(null)
        );

        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldThrowExceptionWhenAddressLookupZipCodeFormatIsInvalid() {
        assertThrows(
                IllegalArgumentException.class,
                () -> addressService.findAddressByZipCode("12345")
        );

        verifyNoInteractions(viaCepClient);
    }

    @Test
    void shouldFillAddressFromZipCodeAndPreserveNumber() {
        when(viaCepClient.find("59900000"))
                .thenReturn(new ViaCepStoreResponse(
                        "59900-000",
                        "Rua Principal",
                        "",
                        "Centro",
                        "Pau dos Ferros",
                        "RN",
                        false
                ))
        ;

        AddressModel address = new AddressModel();
        address.setZipCode("59900-000");
        address.setNumber("100");
        address.setComplement("Próximo à praça");

        addressService.applyZipCodeLookup(address);

        assertAll(
                () -> assertEquals("59900-000", address.getZipCode()),
                () -> assertEquals("Rua Principal", address.getStreet()),
                () -> assertEquals("Centro", address.getNeighborhood()),
                () -> assertEquals("Pau dos Ferros", address.getCity()),
                () -> assertEquals("RN", address.getState()),
                () -> assertEquals("100", address.getNumber()),
                () -> assertEquals("Próximo à praça", address.getComplement())
        );

        verify(viaCepClient).find("59900000");
    }

    @Test
    void shouldPreserveSubmittedAddressWhenViaCepIsUnavailable() {
        when(viaCepClient.find("59900000"))
                .thenThrow(new ZipCodeLookupException("Connection refused"));

        AddressModel address = new AddressModel();
        address.setZipCode("59900-000");
        address.setStreet("Rua Informada");
        address.setNumber("100");
        address.setNeighborhood("Centro");
        address.setCity("Natal");
        address.setState("RN");
        address.setComplement("Casa");

        addressService.applyZipCodeLookup(address);

        assertAll(
                () -> assertEquals("59900-000", address.getZipCode()),
                () -> assertEquals("Rua Informada", address.getStreet()),
                () -> assertEquals("100", address.getNumber()),
                () -> assertEquals("Centro", address.getNeighborhood()),
                () -> assertEquals("Natal", address.getCity()),
                () -> assertEquals("RN", address.getState()),
                () -> assertEquals("Casa", address.getComplement())
        );
    }

    @Test
    void shouldPreserveSubmittedAddressWhenZipCodeDoesNotExist() {
        when(viaCepClient.find("00000000"))
                .thenReturn(new ViaCepStoreResponse(null, null, null, null, null, null, true));
        AddressModel address = new AddressModel();
        address.setZipCode("00000-000");
        address.setStreet("Rua Informada");
        address.setNumber("100");
        address.setNeighborhood("Centro");
        address.setCity("Natal");
        address.setState("RN");

        addressService.applyZipCodeLookup(address);

        assertEquals("Rua Informada", address.getStreet());
        assertEquals("Natal", address.getCity());
    }

    @Test
    void shouldPreserveSubmittedStreetAndNeighborhoodWhenZipCodeIsCityWide() {
        when(viaCepClient.find("59965000"))
                .thenReturn(new ViaCepStoreResponse("59965-000", "", "", "", "Alexandria", "RN", false));
        AddressModel address = new AddressModel();
        address.setZipCode("59965-000");
        address.setStreet("Rua Informada");
        address.setNumber("100");
        address.setNeighborhood("Centro");
        address.setCity("Alexandria");
        address.setState("RN");

        addressService.applyZipCodeLookup(address);

        assertEquals("Rua Informada", address.getStreet());
        assertEquals("Centro", address.getNeighborhood());
    }

    @Test
    void shouldRejectIncompleteAddressWhenViaCepIsUnavailable() {
        when(viaCepClient.find("59900000"))
                .thenThrow(new ZipCodeLookupException("Connection refused"));

        AddressModel address = new AddressModel();
        address.setZipCode("59900-000");
        address.setNumber("100");

        assertThrows(
                VioletedRule.class,
                () -> addressService.applyZipCodeLookup(address)
        );
    }
}
