package br.com.comandavision.api.produto;

import java.util.List;
import java.util.Objects;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.com.comandavision.api.categoria.Categoria;
import br.com.comandavision.api.categoria.CategoriaInativaException;
import br.com.comandavision.api.categoria.CategoriaNaoEncontradaException;
import br.com.comandavision.api.categoria.CategoriaRepository;
import br.com.comandavision.api.produto.dto.AtualizarProdutoRequest;
import br.com.comandavision.api.produto.dto.CriarProdutoRequest;
import br.com.comandavision.api.produto.dto.ProdutoResponse;

@Service
public class ProdutoService {

    private final ProdutoRepository produtoRepository;
    private final CategoriaRepository categoriaRepository;

    public ProdutoService(ProdutoRepository produtoRepository, CategoriaRepository categoriaRepository) {
        this.produtoRepository = produtoRepository;
        this.categoriaRepository = categoriaRepository;
    }

    @Transactional
    public ProdutoResponse criar(CriarProdutoRequest request) {
        Categoria categoria = categoriaRepository.findById(request.categoriaId())
                .orElseThrow(() -> new CategoriaNaoEncontradaException(request.categoriaId()));

        if (!categoria.isAtiva()) {
            throw new CategoriaInativaException(categoria.getId());
        }

        Produto produto = new Produto(
                categoria,
                request.nome(),
                request.descricao(),
                request.preco(),
                request.imagemUrl());

        Produto produtoSalvo = produtoRepository.save(produto);

        return ProdutoResponse.from(produtoSalvo);
    }

    @Transactional(readOnly = true)
    public List<ProdutoResponse> listar() {
        return produtoRepository.findAll(Sort.by(Sort.Direction.ASC, "nome"))
                .stream()
                .map(ProdutoResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProdutoResponse buscarPorId(Long id) {
        Produto produto = produtoRepository.findById(id)
                .orElseThrow(() -> new ProdutoNaoEncontradoException(id));

        return ProdutoResponse.from(produto);
    }

    @Transactional
    public ProdutoResponse atualizar(Long id, AtualizarProdutoRequest request) {
        Produto produto = produtoRepository.findById(id)
                .orElseThrow(() -> new ProdutoNaoEncontradoException(id));

        Categoria categoria = categoriaRepository.findById(request.categoriaId())
                .orElseThrow(() -> new CategoriaNaoEncontradaException(request.categoriaId()));

        // Manter a categoria atual é permitido mesmo se ela foi desativada; mover para outra inativa, não.
        boolean trocouCategoria = !Objects.equals(produto.getCategoria().getId(), request.categoriaId());

        if (trocouCategoria && !categoria.isAtiva()) {
            throw new CategoriaInativaException(request.categoriaId());
        }

        produto.setNome(request.nome());
        produto.setDescricao(request.descricao());
        produto.setPreco(request.preco());
        produto.setCategoria(categoria);
        produto.setImagemUrl(request.imagemUrl());
        produto.setAtivo(request.ativo());

        return ProdutoResponse.from(produto);
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<ProdutoResponse> listarPaginados(int page, int size, String busca, Boolean ativo, Long categoriaId) {
        if (page < 0 || size < 1 || size > 100 || (categoriaId != null && categoriaId < 1))
            throw new CatalogoParametroException("Pagina deve ser >= 0, tamanho entre 1 e 100 e categoria positiva");
        String termo = busca == null ? "" : busca.strip();
        if (termo.length() > 120) throw new CatalogoParametroException("Busca deve ter no maximo 120 caracteres");
        org.springframework.data.jpa.domain.Specification<Produto> filtros = (root, query, cb) -> {
            var predicados = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (ativo != null) predicados.add(cb.equal(root.get("ativo"), ativo));
            if (categoriaId != null) predicados.add(cb.equal(root.get("categoria").get("id"), categoriaId));
            if (!termo.isEmpty()) {
                String literal = termo.toLowerCase(java.util.Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
                predicados.add(cb.like(cb.lower(root.get("nome")), "%" + literal + "%", '\\'));
            }
            return cb.and(predicados.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        return produtoRepository.findAll(filtros,
            org.springframework.data.domain.PageRequest.of(page, size, Sort.by("nome").ascending().and(Sort.by("id"))))
            .map(ProdutoResponse::from);
    }


    @Transactional
    public void excluir(Long id) {
        if (!produtoRepository.existsById(id)) throw new ProdutoNaoEncontradoException(id);
        if (produtoRepository.excluirNuncaUtilizado(id) == 0)
            throw new CatalogoConflitoException("Produto utilizado ou com historico anterior nao verificavel. Inative o produto para preservar o historico");
    }

}
