package br.com.ateliedigital.review.integration.ia;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ReviewSummaryClientTest {
    private static final String BASE_URL = "http://ia.test/api/v1";
    private static final String SUMMARY_URL = BASE_URL + "/ia/reviews/summary/?product_id=10";

    private MockRestServiceServer server;
    private ReviewSummaryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ReviewSummaryClient(builder.build());
    }

    @Test
    @DisplayName("Summary content returned by the IA API is trimmed and returned")
    void summarize() {
        server.expect(requestTo(SUMMARY_URL)).andExpect(method(GET))
                .andRespond(withSuccess("{\"content\": \"  Clientes satisfeitos.  \"}", MediaType.APPLICATION_JSON));

        assertThat(client.summarize(10)).isEqualTo("Clientes satisfeitos.");
        server.verify();
    }

    @Test
    @DisplayName("IA API error becomes 503")
    void summarizeServerError() {
        server.expect(requestTo(SUMMARY_URL)).andRespond(withServerError());

        assertThatThrownBy(() -> client.summarize(10)).isInstanceOfSatisfying(ReviewSummaryUnavailableException.class,
                exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("Connection error becomes 503")
    void summarizeConnectionError() {
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(request -> { throw new java.net.ConnectException("Connection refused"); });

        assertThatThrownBy(() -> client.summarize(10)).isInstanceOf(ReviewSummaryUnavailableException.class);
    }

    @Test
    @DisplayName("Blank or missing content becomes 503")
    void summarizeBlank() {
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"content\": \"  \"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.summarize(10)).isInstanceOf(ReviewSummaryUnavailableException.class);
    }

    @Test
    @DisplayName("Empty body becomes 503")
    void summarizeEmptyBody() {
        server.expect(requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.OK));

        assertThatThrownBy(() -> client.summarize(10)).isInstanceOf(ReviewSummaryUnavailableException.class);
    }
}
