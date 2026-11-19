
package br.com.comandavision.api.produto;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import br.com.comandavision.api.categoria.*;
class CatalogoServiceTest {
    final ProdutoRepository produtos=mock(ProdutoRepository.class);
    final CategoriaRepository categorias=mock(CategoriaRepository.class);
    final ProdutoService service=new ProdutoService(produtos,categorias);
    @Test void paginaValidaEOrdenacaoEstavel() {
        when(produtos.findAll(any(Specification.class),any(Pageable.class))).thenReturn(Page.empty());
        assertTrue(service.listarPaginados(2,20,"  cafe  ",true,1L).isEmpty());
        verify(produtos).findAll(any(Specification.class),eq(PageRequest.of(2,20,Sort.by("nome").ascending().and(Sort.by("id")))));
    }
    @Test void limitesInvalidosNaoConsultamBanco() {
        assertThrows(CatalogoParametroException.class,()->service.listarPaginados(-1,20,null,null,null));
        assertThrows(CatalogoParametroException.class,()->service.listarPaginados(0,0,null,null,null));
        assertThrows(CatalogoParametroException.class,()->service.listarPaginados(0,101,null,null,null));
        assertThrows(CatalogoParametroException.class,()->service.listarPaginados(0,20,null,null,0L));
        assertThrows(CatalogoParametroException.class,()->service.listarPaginados(0,20,"x".repeat(121),null,null));
        verifyNoInteractions(produtos);
    }
    @Test void exclusaoSomenteNovoNuncaUtilizado() {
        when(produtos.existsById(1L)).thenReturn(true);
        when(produtos.excluirNuncaUtilizado(1L)).thenReturn(1);
        service.excluir(1L);
        verify(produtos).excluirNuncaUtilizado(1L);
    }
    @Test void legadoOuUsoConcorrenteBloqueia() {
        when(produtos.existsById(1L)).thenReturn(true);
        assertThrows(CatalogoConflitoException.class,()->service.excluir(1L));
    }
    @Test void inexistenteRetorna404() {
        assertThrows(ProdutoNaoEncontradoException.class,()->service.excluir(1L));
        verify(produtos,never()).excluirNuncaUtilizado(any());
    }
    @Test void categoriaComProdutoInclusiveInativoBloqueia() {
        var cat=new Categoria("Bebida",null);
        when(categorias.findById(1L)).thenReturn(Optional.of(cat));
        when(categorias.possuiProdutos(1L)).thenReturn(true);
        assertThrows(CatalogoConflitoException.class,()->new CategoriaService(categorias).excluir(1L));
        verify(categorias,never()).delete(any());
    }
    @Test void categoriaVaziaExcluiComFlush() {
        var cat=new Categoria("Vazia",null);
        when(categorias.findById(1L)).thenReturn(Optional.of(cat));
        new CategoriaService(categorias).excluir(1L);
        verify(categorias).delete(cat);verify(categorias).flush();
    }
    @Test void contagensIncluemZero() {
        when(categorias.contarProdutosPorCategoria()).thenReturn(List.of(new Object[]{1L,3L},new Object[]{2L,0L}));
        assertEquals(Map.of("1",3L,"2",0L),new CategoriaService(categorias).contagens());
    }
}
