package br.com.pixkeys.observability;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/pix-keys");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    /** Roda o filtro e devolve o correlation id que estava no MDC durante a requisição. */
    private String filterAndCaptureMdc() throws Exception {
        AtomicReference<String> seenByChain = new AtomicReference<>();
        FilterChain chain = (req, res) -> seenByChain.set(MDC.get(CorrelationIdFilter.MDC_KEY));
        filter.doFilter(request, response, chain);
        return seenByChain.get();
    }

    @Test
    @DisplayName("sem header: gera um UUID, coloca no MDC e devolve no header da resposta")
    void generatesIdWhenHeaderIsAbsent() throws Exception {
        String inMdc = filterAndCaptureMdc();

        assertThatCode(() -> UUID.fromString(inMdc)).doesNotThrowAnyException();
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(inMdc);
    }

    @Test
    @DisplayName("header com UUID válido: reaproveita o id do cliente (normalizado para minúsculas)")
    void reusesValidUuidFromClient() throws Exception {
        String received = "3F6C1C1E-6A52-4F0B-9E57-0D3B5D6F2A11";
        request.addHeader(CorrelationIdFilter.HEADER, received);

        String inMdc = filterAndCaptureMdc();

        assertThat(inMdc).isEqualTo(received.toLowerCase());
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(received.toLowerCase());
    }

    @ParameterizedTest(name = "\"{0}\" é descartado")
    @DisplayName("header fora do formato UUID é trocado por um id novo (sem dado pessoal nem injeção no log)")
    @ValueSource(strings = {VALID_CPF, "ana@exemplo.com", "abc", "3f6c1c1e-6a52-4f0b-9e57-0d3b5d6f2a11\nFAKE LOG",
            "3f6c1c1e-6a52-4f0b-9e57-0d3b5d6f2a11-extra", ""})
    void replacesInvalidHeader(String received) throws Exception {
        request.addHeader(CorrelationIdFilter.HEADER, received);

        String inMdc = filterAndCaptureMdc();

        assertThat(inMdc).isNotEqualTo(received).doesNotContain("\n");
        assertThatCode(() -> UUID.fromString(inMdc)).doesNotThrowAnyException();
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(inMdc);
    }

    @Test
    @DisplayName("o MDC é limpo ao fim da requisição, mesmo quando a cadeia lança exceção")
    void clearsMdcEvenOnFailure() {
        FilterChain failing = (req, res) -> {
            throw new IllegalStateException("falha");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, failing))
                .isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }
}
