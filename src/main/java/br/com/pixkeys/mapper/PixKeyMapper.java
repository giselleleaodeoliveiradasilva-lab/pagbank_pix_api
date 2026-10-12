package br.com.pixkeys.mapper;

import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.PixKey;
import org.springframework.stereotype.Component;

@Component
public class PixKeyMapper {

    public PixKeyResponse toResponse(PixKey pixKey) {
        return new PixKeyResponse(
                pixKey.getId(),
                pixKey.getKeyType(),
                pixKey.getKeyValue(),
                pixKey.getStatus(),
                pixKey.getCreatedAt(),
                pixKey.getInactivatedAt()
        );
    }
}
