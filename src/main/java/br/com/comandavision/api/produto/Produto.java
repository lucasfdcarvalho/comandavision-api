package br.com.comandavision.api.produto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import br.com.comandavision.api.categoria.Categoria;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "produtos")
public class Produto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "categoria_id", nullable = false)
    private Categoria categoria;

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(length = 500)
    private String descricao;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal preco;

    @Column(name = "imagem_url")
    private String imagemUrl;

    @Column(nullable = false)
    private boolean ativo = true;

    // Mantido somente pelos defaults/triggers do banco; ausencia em objeto novo nao autoriza exclusao.
    @Column(name = "historico_protegido", insertable = false, updatable = false)
    private Boolean historicoProtegido;

    @Column(name = "vinculos_atuais", insertable = false, updatable = false)
    private Long vinculosAtuais;

    public boolean isExclusaoPermitida() { return Boolean.FALSE.equals(historicoProtegido) && Long.valueOf(0).equals(vinculosAtuais); }

    @CreationTimestamp
    @Column(name = "criado_em", nullable = false, updatable = false)
    private OffsetDateTime criadoEm;

    @UpdateTimestamp
    @Column(name = "atualizado_em", nullable = false)
    private OffsetDateTime atualizadoEm;

    protected Produto() {

    }

    public Produto(Categoria categoria, String nome, String descricao, BigDecimal preco) {
        this(categoria, nome, descricao, preco, null);
    }

    public Produto(Categoria categoria, String nome, String descricao, BigDecimal preco, String imagemUrl) {
        this.categoria = categoria;
        this.nome = nome;
        this.descricao = descricao;
        this.preco = preco;
        this.imagemUrl = imagemUrl;
    }

    public Long getId() {
        return this.id;
    }

    public Categoria getCategoria() {
        return this.categoria;
    }

    public String getNome() {
        return this.nome;
    }

    public String getDescricao() {
        return this.descricao;
    }

    public BigDecimal getPreco() {
        return this.preco;
    }

    public String getImagemUrl() {
        return this.imagemUrl;
    }

    public boolean isAtivo() {
        return this.ativo;
    }

    public OffsetDateTime getCriadoEm() {
        return this.criadoEm;
    }

    public OffsetDateTime getAtualizadoEm() {
        return this.atualizadoEm;
    }

    public void setCategoria(Categoria categoria) {
        this.categoria = categoria;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }

    public void setDescricao(String descricao) {
        this.descricao = descricao;
    }

    public void setPreco(BigDecimal preco) {
        this.preco = preco;
    }

    public void setImagemUrl(String imagemUrl) {
        this.imagemUrl = imagemUrl;
    }

    public void setAtivo(boolean ativo) {
        this.ativo = ativo;
    }

}
