package br.com.comandavision.api.comanda.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Só o motivo vem do cliente. Autor e data são definidos pelo servidor.
@Schema(description = "Dados para cancelar uma comanda aberta")
public record CancelarComandaRequest(
        @Schema(description = "Motivo do cancelamento (3 a 500 caracteres, sem contar espaços nas extremidades)", example = "Cliente desistiu antes do preparo", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "O motivo do cancelamento é obrigatório")
        @Size(min = 3, max = 500, message = "O motivo deve ter entre 3 e 500 caracteres")
        String motivo) {

    public CancelarComandaRequest {
        // Normaliza antes da validação: "  ab  " tem menos de 3 caracteres úteis.
        motivo = br.com.comandavision.api.comanda.Comanda.normalizarMotivo(motivo);
    }
}
