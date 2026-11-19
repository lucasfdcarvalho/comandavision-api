package br.com.comandavision.api.categoria;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoriaRepository extends JpaRepository<Categoria, Long> {


    @org.springframework.data.jpa.repository.Query("select c.id, count(p.id) from Categoria c left join Produto p on p.categoria = c group by c.id")
    java.util.List<Object[]> contarProdutosPorCategoria();
    @org.springframework.data.jpa.repository.Query("select count(p) > 0 from Produto p where p.categoria.id = :id")
    boolean possuiProdutos(@org.springframework.data.repository.query.Param("id") Long id);

}
