package br.com.pixkeys.observability;

import br.com.pixkeys.enums.PixKeyType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Métricas de negócio das chaves PIX. A única tag é o tipo da chave: o valor nunca vira tag,
 * porque é dado pessoal e explodiria a cardinalidade das séries.
 * <p>
 * Os contadores são registrados na criação, para que todos os tipos apareçam zerados no /actuator/prometheus
 * antes do primeiro evento.
 */
@Component
public class PixKeyMetrics {

    // Sem o sufixo "created": o Prometheus o reserva para timestamps e o removeria do nome.
    static final String REGISTRATIONS = "pix.keys.registrations";
    static final String INACTIVATIONS = "pix.keys.inactivations";
    static final String REPLAYS = "pix.keys.idempotent.replays";

    private final Map<PixKeyType, Counter> created = new EnumMap<>(PixKeyType.class);
    private final Map<PixKeyType, Counter> inactivated = new EnumMap<>(PixKeyType.class);
    private final Counter replays;

    public PixKeyMetrics(MeterRegistry registry) {
        this.replays = Counter.builder(REPLAYS)
                .description("Cadastros repetidos com a mesma Idempotency-Key, sem criar chave nova")
                .register(registry);
        for (PixKeyType type : PixKeyType.values()) {
            created.put(type, counter(registry, REGISTRATIONS, "Chaves PIX cadastradas", type));
            inactivated.put(type, counter(registry, INACTIVATIONS, "Chaves PIX inativadas", type));
        }
    }

    public void keyCreated(PixKeyType type) {
        created.get(type).increment();
    }

    public void keyInactivated(PixKeyType type) {
        inactivated.get(type).increment();
    }

    /** Retry com a mesma Idempotency-Key que não criou nada de novo. */
    public void creationReplayed() {
        replays.increment();
    }

    private static Counter counter(MeterRegistry registry, String name, String description, PixKeyType type) {
        return Counter.builder(name)
                .description(description)
                .tag("type", type.name())
                .register(registry);
    }
}
