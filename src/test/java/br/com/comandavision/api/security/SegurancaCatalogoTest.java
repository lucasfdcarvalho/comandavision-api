
package br.com.comandavision.api.security;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import br.com.comandavision.api.produto.*;
import br.com.comandavision.api.categoria.*;
@WebMvcTest({ProdutoController.class,CategoriaController.class})
@Import({SecurityConfig.class,AutenticacaoNaoRealizadaHandler.class,AcessoNegadoHandler.class})
class SegurancaCatalogoTest {
 @Autowired MockMvc mvc;
 @MockitoBean ProdutoService produtos;
 @MockitoBean CategoriaService categorias;
 @MockitoBean JwtDecoder decoder;
 @Test void anonimoNaoPodeExcluir() throws Exception {
  mvc.perform(delete("/api/produtos/1")).andExpect(status().isUnauthorized());
  mvc.perform(delete("/api/categorias/1")).andExpect(status().isUnauthorized());
  verifyNoInteractions(produtos,categorias);
 }
 @Test void funcionarioNaoPodeExcluir() throws Exception {
  for(String path:new String[]{"/api/produtos/1","/api/categorias/1"})
   mvc.perform(delete(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_FUNCIONARIO")))).andExpect(status().isForbidden());
  verifyNoInteractions(produtos,categorias);
 }
 @Test void donoPodeExcluir() throws Exception {
  for(String path:new String[]{"/api/produtos/1","/api/categorias/1"})
   mvc.perform(delete(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DONO")))).andExpect(status().isNoContent());
  verify(produtos).excluir(1L);verify(categorias).excluir(1L);
 }
 @Test void paginaEContagensMantemAcessoFuncionario() throws Exception {
  when(produtos.listarPaginados(0,20,null,null,null)).thenReturn(org.springframework.data.domain.Page.empty());
  when(categorias.contagens()).thenReturn(java.util.Map.of("1",2L));
  mvc.perform(get("/api/produtos/paginados").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_FUNCIONARIO"))))
    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
  mvc.perform(get("/api/categorias/contagens").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_FUNCIONARIO"))))
    .andExpect(status().isOk()).andExpect(jsonPath("$.1").value(2));
 }
}
