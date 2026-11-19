package br.com.comandavision.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import br.com.comandavision.api.comanda.ComandaController;
import br.com.comandavision.api.comanda.ComandaService;
import br.com.comandavision.api.comanda.dto.CancelarComandaRequest;

@WebMvcTest(ComandaController.class)
@Import({
        SecurityConfig.class,
        AutenticacaoNaoRealizadaHandler.class,
        AcessoNegadoHandler.class
})
class SegurancaComandaTest {
    private static final UUID FUNCIONARIO_ID = UUID.fromString("b35bbcb0-1128-45a2-bd16-cb8d99be154f");
    private static final UUID DONO_ID = UUID.fromString("35f72406-1291-45cb-a637-8404a687c931");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ComandaService comandaService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private static RequestPostProcessor usuario(UUID id, String papel) {
        return jwt()
                .jwt(token -> token.subject(id.toString()).claim("user_role", papel))
                .authorities(new SimpleGrantedAuthority("ROLE_" + papel));
    }

    private static MockHttpServletRequestBuilder cancelar(String corpo) {
        MockHttpServletRequestBuilder requisicao = patch("/api/comandas/10/cancelar-com-motivo");
        return corpo == null ? requisicao : requisicao.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }

    @Test
    void devePermitirListarAReceberParaFuncionario() throws Exception {
        mockMvc.perform(get("/api/comandas/a-receber")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_FUNCIONARIO"))))
                .andExpect(status().isOk());

        verify(comandaService).listarAReceber();
    }

    @Test
    void devePermitirListarAReceberParaDono() throws Exception {
        mockMvc.perform(get("/api/comandas/a-receber")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DONO"))))
                .andExpect(status().isOk());

        verify(comandaService).listarAReceber();
    }

    @Test
    void deveNegarListagemAReceberSemAutenticacao() throws Exception {
        mockMvc.perform(get("/api/comandas/a-receber"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(comandaService);
    }

    // ---- Cancelamento auditável ----

    @Test
    void devePermitirCancelamentoParaFuncionarioUsandoAutorDoToken() throws Exception {
        mockMvc.perform(cancelar("{\"motivo\":\"  Cliente desistiu  \"}")
                .with(usuario(FUNCIONARIO_ID, "FUNCIONARIO")))
                .andExpect(status().isOk());

        verify(comandaService).cancelar(10L, new CancelarComandaRequest("Cliente desistiu"), FUNCIONARIO_ID);
    }

    @Test
    void devePermitirCancelamentoParaDonoUsandoAutorDoToken() throws Exception {
        mockMvc.perform(cancelar("{\"motivo\":\"Mesa lançada em duplicidade\"}")
                .with(usuario(DONO_ID, "DONO")))
                .andExpect(status().isOk());

        verify(comandaService).cancelar(10L, new CancelarComandaRequest("Mesa lançada em duplicidade"), DONO_ID);
    }

    @Test
    void deveIgnorarAutorEnviadoNoCorpo() throws Exception {
        UUID forjado = UUID.fromString("00000000-0000-0000-0000-000000000001");
        int status = mockMvc.perform(cancelar("{\"motivo\":\"Cliente desistiu\",\"canceladaPor\":\""
                + forjado + "\",\"canceladaPorNome\":\"Outra pessoa\"}")
                .with(usuario(FUNCIONARIO_ID, "FUNCIONARIO")))
                .andReturn().getResponse().getStatus();

        // Em qualquer configuração do Jackson (ignorar ou recusar campos desconhecidos),
        // o autor informado no corpo nunca chega ao serviço.
        verify(comandaService, never()).cancelar(any(), any(), eq(forjado));
        if (status == 200) {
            verify(comandaService).cancelar(10L, new CancelarComandaRequest("Cliente desistiu"), FUNCIONARIO_ID);
        } else {
            assertEquals(400, status);
            verifyNoInteractions(comandaService);
        }
    }

    @Test
    void deveNegarCancelamentoSemAutenticacao() throws Exception {
        mockMvc.perform(cancelar("{\"motivo\":\"Cliente desistiu\"}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(comandaService);
    }

    @Test
    void deveNegarCancelamentoParaTokenSemPapelPermitido() throws Exception {
        mockMvc.perform(cancelar("{\"motivo\":\"Cliente desistiu\"}")
                .with(jwt().jwt(token -> token.subject(FUNCIONARIO_ID.toString()))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(comandaService);
    }

    @Test
    void deveExigirCorpoNoCancelamento() throws Exception {
        mockMvc.perform(cancelar(null).with(usuario(FUNCIONARIO_ID, "FUNCIONARIO")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(comandaService);
    }

    @Test
    void deveRecusarMotivoAusenteBrancoOuForaDoTamanho() throws Exception {
        String longo = "a".repeat(501);
        for (String corpo : new String[] {
                "{}",
                "{\"motivo\":null}",
                "{\"motivo\":\"\"}",
                "{\"motivo\":\"     \"}",
                "{\"motivo\":\"ab\"}",
                "{\"motivo\":\"   ab   \"}",
                "{\"motivo\":\"" + longo + "\"}" }) {
            mockMvc.perform(cancelar(corpo).with(usuario(DONO_ID, "DONO")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(comandaService);
    }

    @Test
    void deveAceitarMotivoNosLimitesAposRemoverEspacos() throws Exception {
        String quinhentos = "a".repeat(500);
        mockMvc.perform(cancelar("{\"motivo\":\"  abc  \"}").with(usuario(DONO_ID, "DONO")))
                .andExpect(status().isOk());
        mockMvc.perform(cancelar("{\"motivo\":\"   " + quinhentos + "   \"}").with(usuario(DONO_ID, "DONO")))
                .andExpect(status().isOk());

        verify(comandaService).cancelar(10L, new CancelarComandaRequest("abc"), DONO_ID);
        verify(comandaService).cancelar(10L, new CancelarComandaRequest(quinhentos), DONO_ID);
    }
}
