package br.com.comandavision.api.categoria;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.com.comandavision.api.categoria.dto.CategoriaResponse;
import br.com.comandavision.api.categoria.dto.CriarCategoriaRequest;
import br.com.comandavision.api.categoria.dto.AtualizarCategoriaRequest;

@Service
public class CategoriaService {

    private final CategoriaRepository categoriaRepository;

    public CategoriaService(CategoriaRepository categoriaRepository) {
        this.categoriaRepository = categoriaRepository;
    }

    @Transactional
    public CategoriaResponse criar(CriarCategoriaRequest request) {
        Categoria categoria = new Categoria(request.nome(), request.descricao());

        Categoria categoriaSalva = categoriaRepository.save(categoria);

        return CategoriaResponse.from(categoriaSalva);
    }

    @Transactional(readOnly = true)
    public List<CategoriaResponse> listar() {
        return categoriaRepository.findAll().stream()
                .map(CategoriaResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public CategoriaResponse buscarPorId(Long id) {
        Categoria categoria = categoriaRepository.findById(id)
                .orElseThrow(() -> new CategoriaNaoEncontradaException(id));

        return CategoriaResponse.from(categoria);
    }

    @Transactional
    public CategoriaResponse atualizar(Long id, AtualizarCategoriaRequest request) {
        Categoria categoria = categoriaRepository.findById(id)
                .orElseThrow(() -> new CategoriaNaoEncontradaException(id));

        categoria.setNome(request.nome());
        categoria.setDescricao(request.descricao());
        categoria.setAtiva(request.ativa());

        return CategoriaResponse.from(categoria);
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, Long> contagens() {
        var resultado = new java.util.LinkedHashMap<String, Long>();
        for (Object[] linha : categoriaRepository.contarProdutosPorCategoria())
            resultado.put(linha[0].toString(), ((Number) linha[1]).longValue());
        return resultado;
    }
    @Transactional
    public void excluir(Long id) {
        Categoria categoria = categoriaRepository.findById(id).orElseThrow(() -> new CategoriaNaoEncontradaException(id));
        if (categoriaRepository.possuiProdutos(id))
            throw new br.com.comandavision.api.produto.CatalogoConflitoException(
                "Categoria possui produtos vinculados, inclusive inativos. Reorganize os produtos ou inative a categoria");
        // FK ON DELETE RESTRICT protege contra novos vinculos concorrentes.
        categoriaRepository.delete(categoria);
        categoriaRepository.flush();
    }

}
