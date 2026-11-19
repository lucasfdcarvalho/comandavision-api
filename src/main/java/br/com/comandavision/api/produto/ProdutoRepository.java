package br.com.comandavision.api.produto;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProdutoRepository extends JpaRepository<Produto, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Produto> {


    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query(value = "delete from comandavision.produtos where id = :id and historico_protegido = false and vinculos_atuais = 0", nativeQuery = true)
    int excluirNuncaUtilizado(@org.springframework.data.repository.query.Param("id") Long id);

}
