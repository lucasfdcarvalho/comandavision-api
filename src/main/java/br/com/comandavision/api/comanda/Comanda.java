package br.com.comandavision.api.comanda;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Table;

@Entity
@Table(name = "comandas")
public class Comanda {
    public static final int MOTIVO_MINIMO = 3;
    public static final int MOTIVO_MAXIMO = 500;
    static final int NOME_MAXIMO = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String identificacao;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusComanda status = StatusComanda.ABERTA;

    @Column(length = 500)
    private String observacao;

    @CreationTimestamp
    @Column(name = "aberta_em", nullable = false, updatable = false)
    private OffsetDateTime abertaEm;

    @Column(name = "fechada_em")
    private OffsetDateTime fechadaEm;

    @UpdateTimestamp
    @Column(name = "atualizado_em", nullable = false)
    private OffsetDateTime atualizadoEm;

    // Auditoria do cancelamento. Nula em comandas não canceladas e nas canceladas antes
    // da V12. Sem setters: só cancelar() grava, e o banco impede alteração posterior.
    @Column(name = "cancelada_por")
    private UUID canceladaPor;

    @Column(name = "cancelada_por_nome", length = NOME_MAXIMO)
    private String canceladaPorNome;

    @Column(name = "motivo_cancelamento", length = MOTIVO_MAXIMO)
    private String motivoCancelamento;

    @Column(name = "cancelada_em")
    private OffsetDateTime canceladaEm;

    protected Comanda() {
    }

    public Comanda(String identificacao, String observacao) {
        this.identificacao = identificacao;
        this.observacao = observacao;
    }

    public Long getId() {
        return id;
    }

    public String getIdentificacao() {
        return identificacao;
    }

    public StatusComanda getStatus() {
        return status;
    }

    public String getObservacao() {
        return observacao;
    }

    public OffsetDateTime getAbertaEm() {
        return abertaEm;
    }

    public OffsetDateTime getFechadaEm() {
        return fechadaEm;
    }

    public OffsetDateTime getAtualizadoEm() {
        return atualizadoEm;
    }

    public UUID getCanceladaPor() {
        return canceladaPor;
    }

    public String getCanceladaPorNome() {
        return canceladaPorNome;
    }

    public String getMotivoCancelamento() {
        return motivoCancelamento;
    }

    public OffsetDateTime getCanceladaEm() {
        return canceladaEm;
    }

    public void setIdentificacao(String identificacao) {
        this.identificacao = identificacao;
    }

    public void setObservacao(String observacao) {
        this.observacao = observacao;
    }

    public void fechar() {
        if (this.status != StatusComanda.ABERTA) {
            throw new IllegalStateException("Somente uma comanda aberta pode ser fechada");
        }

        this.status = StatusComanda.FECHADA;
        this.fechadaEm = OffsetDateTime.now();
    }

    // Autor e data vêm do servidor. Os itens não são alterados: o cancelamento preserva
    // o que foi lançado. fechadaEm continua sendo preenchida porque o dashboard lista
    // comandas encerradas (FECHADA e CANCELADA) por essa data.
    public static String normalizarMotivo(String motivo) {
        // Inclui NBSP e BOM, que String.strip() nao remove mas sao espacos no cliente.
        return motivo == null ? null : motivo.replaceAll(
                "^[\\p{javaWhitespace}\\p{Z}\uFEFF]+|[\\p{javaWhitespace}\\p{Z}\uFEFF]+$", "");
    }

    public void cancelar(String motivo, UUID autorId, String autorNome) {
        if (this.status != StatusComanda.ABERTA) {
            throw new IllegalStateException("Somente uma comanda aberta pode ser cancelada");
        }
        if (autorId == null) {
            throw new CancelamentoComandaInvalidoException("O usuário responsável pelo cancelamento é obrigatório");
        }
        String motivoNormalizado = normalizarMotivo(motivo);
        if (motivoNormalizado == null
                || motivoNormalizado.codePointCount(0, motivoNormalizado.length()) < MOTIVO_MINIMO
                || motivoNormalizado.length() > MOTIVO_MAXIMO) {
            throw new CancelamentoComandaInvalidoException(
                    "O motivo deve ter entre " + MOTIVO_MINIMO + " e " + MOTIVO_MAXIMO + " caracteres");
        }
        String nomeNormalizado = autorNome == null || autorNome.isBlank() ? null : autorNome.strip();
        if (nomeNormalizado != null
                && nomeNormalizado.codePointCount(0, nomeNormalizado.length()) > NOME_MAXIMO) {
            nomeNormalizado = nomeNormalizado.substring(0, nomeNormalizado.offsetByCodePoints(0, NOME_MAXIMO));
        }

        OffsetDateTime agora = OffsetDateTime.now();
        this.status = StatusComanda.CANCELADA;
        this.fechadaEm = agora;
        this.canceladaEm = agora;
        this.canceladaPor = autorId;
        this.canceladaPorNome = nomeNormalizado;
        this.motivoCancelamento = motivoNormalizado;
    }

    public boolean estaAberta() {
        return this.status == StatusComanda.ABERTA;
    }

}
