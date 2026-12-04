package com.jefiro.app247.domain.model.dto.plataforma;

import java.time.Instant;

public record PlataformaAtividadeResponse(
        String id,
        String empresaId,
        String empresaNome,
        String action,
        String entityType,
        String entityId,
        String metadata,
        Instant createdAt
) {
}
