package br.com.comandavision.api.comanda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import br.com.comandavision.api.comanda.dto.AdicionarItemComandaRequest;
import br.com.comandavision.api.comanda.dto.AtualizarItemComandaRequest;
import br.com.comandavision.api.comanda.dto.CancelarComandaRequest;
import br.com.comandavision.api.comanda.dto.ComandaDetalhadaResponse;
import jakarta.persistence.EntityManagerFactory;

// Opt-in: roda somente contra o PostgreSQL local descartável comandavision_test, como
// os demais testes *PostgresTest. Nunca aceita Supabase nem outro host/banco.
@EnabledIfEnvironmentVariable(
        named = "COMANDAVISION_TEST_DB_URL",
        matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/comandavision_test")
@SpringJUnitConfig(ComandaCancelamentoPostgresTest.Configuracao.class)
class ComandaCancelamentoPostgresTest {
    private static final Long COMANDA_ID = 1L;
    private static final Long ITEM_ID = 1L;
    private static final UUID AUTOR = UUID.fromString("b35bbcb0-1128-45a2-bd16-cb8d99be154f");
    // Tempo para considerar que a operação concorrente está parada esperando a trava.
    private static final long ESPERA_TRAVA_MS = 700;

    @Autowired
    DataSource dataSource;
    @Autowired
    ComandaService comandaService;

    @BeforeEach
    void preparar() throws Exception {
        executar("TRUNCATE comandavision.cobrancas_pix, comandavision.pagamentos, "
                + "comandavision.itens_comanda, comandavision.comandas, comandavision.produtos, "
                + "comandavision.categorias RESTART IDENTITY");
        executar("INSERT INTO comandavision.categorias (nome) VALUES ('Bebidas')");
        executar("INSERT INTO comandavision.produtos (categoria_id, nome, preco) VALUES (1, 'Suco', 10.00)");
        executar("INSERT INTO comandavision.comandas (identificacao) VALUES ('Mesa Cancelamento')");
        executar("INSERT INTO comandavision.itens_comanda "
                + "(comanda_id, produto_id, quantidade, preco_unitario, observacao) "
                + "VALUES (1, 1, 2, 10.00, 'sem gelo')");
    }

    // ---- Migração V12 ----

    @Test
    void migracaoCriaColunasNulaveisEPreservaCanceladasAntigas() throws Exception {
        assertEquals(4, consultarInteiro("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'comandavision' AND table_name = 'comandas' "
                + "AND column_name IN ('cancelada_por', 'cancelada_por_nome', 'motivo_cancelamento', 'cancelada_em') "
                + "AND is_nullable = 'YES'"));

        // Histórico anterior à V12: cancelada sem auditoria continua válida.
        executar("INSERT INTO comandavision.comandas (identificacao, status, fechada_em) "
                + "VALUES ('Mesa antiga', 'CANCELADA', CURRENT_TIMESTAMP)");
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.comandas "
                + "WHERE status = 'CANCELADA' AND cancelada_por IS NULL"));
    }

    @Test
    void bancoRecusaAuditoriaIncompletaOuEmComandaNaoCancelada() {
        SQLException semAuditoria = assertThrows(SQLException.class, () -> executar(
                "UPDATE comandavision.comandas SET status = 'CANCELADA', fechada_em = CURRENT_TIMESTAMP WHERE id = 1"));
        assertEquals("23514", semAuditoria.getSQLState());

        SQLException semMotivo = assertThrows(SQLException.class, () -> executar(
                "UPDATE comandavision.comandas SET status = 'CANCELADA', fechada_em = CURRENT_TIMESTAMP, "
                        + "cancelada_por = '" + AUTOR + "', cancelada_em = CURRENT_TIMESTAMP WHERE id = 1"));
        assertEquals("23514", semMotivo.getSQLState());

        SQLException emAberta = assertThrows(SQLException.class, () -> executar(
                "UPDATE comandavision.comandas SET cancelada_por = '" + AUTOR + "', "
                        + "motivo_cancelamento = 'Motivo', cancelada_em = CURRENT_TIMESTAMP WHERE id = 1"));
        assertEquals("23514", emAberta.getSQLState());

        SQLException motivoCurto = assertThrows(SQLException.class, () -> executar(
                "UPDATE comandavision.comandas SET status = 'CANCELADA', fechada_em = CURRENT_TIMESTAMP, "
                        + "cancelada_por = '" + AUTOR + "', motivo_cancelamento = '  ab  ', "
                        + "cancelada_em = CURRENT_TIMESTAMP WHERE id = 1"));
        assertEquals("23514", motivoCurto.getSQLState());
    }

    @Test
    void bancoImpedeReaberturaEAlteracaoDaAuditoria() throws Exception {
        comandaService.cancelar(COMANDA_ID, new CancelarComandaRequest("Cliente desistiu"), AUTOR);

        for (String sql : List.of(
                "UPDATE comandavision.comandas SET status = 'ABERTA' WHERE id = 1",
                "UPDATE comandavision.comandas SET status = 'FECHADA' WHERE id = 1",
                "UPDATE comandavision.comandas SET motivo_cancelamento = 'Outro motivo' WHERE id = 1",
                "UPDATE comandavision.comandas SET cancelada_por = gen_random_uuid() WHERE id = 1",
                "UPDATE comandavision.comandas SET cancelada_em = CURRENT_TIMESTAMP + INTERVAL '1 day' WHERE id = 1")) {
            SQLException erro = assertThrows(SQLException.class, () -> executar(sql), sql);
            assertEquals("23514", erro.getSQLState(), sql);
        }

        // Também vale para canceladas antes da auditoria.
        executar("INSERT INTO comandavision.comandas (identificacao, status, fechada_em) "
                + "VALUES ('Mesa antiga', 'CANCELADA', CURRENT_TIMESTAMP)");
        SQLException reabertura = assertThrows(SQLException.class,
                () -> executar("UPDATE comandavision.comandas SET status = 'ABERTA' WHERE id = 2"));
        assertEquals("23514", reabertura.getSQLState());

        assertEquals("Cliente desistiu", consultarTexto(
                "SELECT motivo_cancelamento FROM comandavision.comandas WHERE id = 1"));
    }

    // ---- Regras do cancelamento ----

    @Test
    void cancelaComandaComItensPreservandoItensEValoresEPersisteAuditoria() throws Exception {
        ComandaDetalhadaResponse resposta = comandaService.cancelar(
                COMANDA_ID, new CancelarComandaRequest("  Pedido lançado na mesa errada  "), AUTOR);

        assertEquals(StatusComanda.CANCELADA, resposta.status());
        assertEquals(new BigDecimal("20.00"), resposta.total());

        try (var conexao = dataSource.getConnection(); var comando = conexao.prepareStatement(
                "SELECT status, cancelada_por, cancelada_por_nome, motivo_cancelamento, cancelada_em, fechada_em "
                        + "FROM comandavision.comandas WHERE id = ?")) {
            comando.setLong(1, COMANDA_ID);
            try (var dados = comando.executeQuery()) {
                assertTrue(dados.next());
                assertEquals("CANCELADA", dados.getString("status"));
                assertEquals(AUTOR, dados.getObject("cancelada_por", UUID.class));
                assertNull(dados.getString("cancelada_por_nome"));
                assertEquals("Pedido lançado na mesa errada", dados.getString("motivo_cancelamento"));
                assertNotNull(dados.getObject("cancelada_em"));
                assertNotNull(dados.getObject("fechada_em"));
            }
        }
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.itens_comanda WHERE comanda_id = 1"));
        assertEquals(new BigDecimal("20.00"), consultarDecimal(
                "SELECT sum(quantidade * preco_unitario) FROM comandavision.itens_comanda WHERE comanda_id = 1"));

        ComandaDetalhadaResponse detalhe = comandaService.buscarPorId(COMANDA_ID);
        assertEquals(AUTOR, detalhe.canceladaPor());
        assertEquals("Pedido lançado na mesa errada", detalhe.motivoCancelamento());
        assertNotNull(detalhe.canceladaEm());
        assertEquals(1, detalhe.itens().size());
    }

    @Test
    void cancelaComandaAbertaSemItens() throws Exception {
        executar("INSERT INTO comandavision.comandas (identificacao) VALUES ('Mesa vazia')");

        ComandaDetalhadaResponse resposta = comandaService.cancelar(
                2L, new CancelarComandaRequest("Aberta por engano"), AUTOR);

        assertEquals(StatusComanda.CANCELADA, resposta.status());
        assertTrue(resposta.itens().isEmpty());
        assertEquals("CANCELADA", consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 2"));
    }

    @Test
    void recusaComandaComPagamentoEmQualquerStatus() throws Exception {
        // Estado legado/improvável (pagamento em comanda aberta), coberto de forma conservadora.
        executar("INSERT INTO comandavision.pagamentos (comanda_id, forma, status, valor) "
                + "VALUES (1, 'DINHEIRO', 'CANCELADO', 5.00)");

        assertThrows(ComandaComMovimentacaoFinanceiraException.class, () -> comandaService.cancelar(
                COMANDA_ID, new CancelarComandaRequest("Cliente desistiu"), AUTOR));

        assertEquals("ABERTA", consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 1"));
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.comandas WHERE cancelada_por IS NULL"));
    }

    @Test
    void recusaComandaComCobrancaPixMesmoEmEstadoFinal() throws Exception {
        executar("INSERT INTO comandavision.pagamentos (comanda_id, forma, status, valor) "
                + "VALUES (1, 'PIX', 'CANCELADO', 5.00)");
        executar("INSERT INTO comandavision.cobrancas_pix "
                + "(pagamento_id, pedido_mercado_pago, qr_code, qr_code_base64, expira_em) "
                + "VALUES (1, 'ORD-TESTE', '0002', 'iVBOR', CURRENT_TIMESTAMP)");

        assertThrows(ComandaComMovimentacaoFinanceiraException.class, () -> comandaService.cancelar(
                COMANDA_ID, new CancelarComandaRequest("Cliente desistiu"), AUTOR));

        assertEquals("ABERTA", consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 1"));
        // Nada financeiro é alterado.
        assertEquals("CANCELADO", consultarTexto("SELECT status FROM comandavision.pagamentos WHERE id = 1"));
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.cobrancas_pix"));
    }

    @Test
    void comandaCanceladaRecusaMutacoesComuns() throws Exception {
        comandaService.cancelar(COMANDA_ID, new CancelarComandaRequest("Cliente desistiu"), AUTOR);

        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.adicionarItem(COMANDA_ID, new AdicionarItemComandaRequest(1L, 1, null)));
        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.atualizarItem(COMANDA_ID, ITEM_ID, new AtualizarItemComandaRequest(5, null)));
        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.removerItem(COMANDA_ID, ITEM_ID));
        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.fechar(COMANDA_ID));
        assertThrows(ComandaNaoEstaAbertaException.class, () -> comandaService.cancelar(
                COMANDA_ID, new CancelarComandaRequest("Outro motivo"), AUTOR));

        assertEquals("CANCELADA", consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 1"));
        assertEquals("Cliente desistiu", consultarTexto(
                "SELECT motivo_cancelamento FROM comandavision.comandas WHERE id = 1"));
        assertEquals(2, consultarInteiro("SELECT quantidade FROM comandavision.itens_comanda WHERE id = 1"));
    }

    // ---- Concorrência ----

    @Test
    void cancelarEFecharSimultaneosTemUmUnicoVencedor() throws Exception {
        CyclicBarrier inicio = new CyclicBarrier(2);

        Object cancelamento;
        Object fechamento;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var primeira = executor.submit(() -> depoisDaBarreira(inicio, () -> comandaService.cancelar(
                    COMANDA_ID, new CancelarComandaRequest("Cliente desistiu"), AUTOR)));
            var segunda = executor.submit(() -> depoisDaBarreira(inicio, () -> comandaService.fechar(COMANDA_ID)));
            cancelamento = primeira.get(15, TimeUnit.SECONDS);
            fechamento = segunda.get(15, TimeUnit.SECONDS);
        }

        List<Object> resultados = List.of(cancelamento, fechamento);
        assertEquals(1, resultados.stream().filter(ComandaDetalhadaResponse.class::isInstance).count());
        assertEquals(1, resultados.stream().filter(ComandaNaoEstaAbertaException.class::isInstance).count());

        String status = consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 1");
        if (cancelamento instanceof ComandaDetalhadaResponse) {
            assertEquals("CANCELADA", status);
            assertEquals(1, consultarInteiro(
                    "SELECT count(*) FROM comandavision.comandas WHERE id = 1 AND cancelada_por IS NOT NULL"));
        } else {
            assertEquals("FECHADA", status);
            assertEquals(1, consultarInteiro(
                    "SELECT count(*) FROM comandavision.comandas WHERE id = 1 AND cancelada_por IS NULL"));
        }
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.itens_comanda"));
    }

    @Test
    void cancelarEAdicionarItemSimultaneosNaoDeixamItemDepoisDoCancelamento() throws Exception {
        CyclicBarrier inicio = new CyclicBarrier(2);

        Object cancelamento;
        Object adicao;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var primeira = executor.submit(() -> depoisDaBarreira(inicio, () -> comandaService.cancelar(
                    COMANDA_ID, new CancelarComandaRequest("Cliente desistiu"), AUTOR)));
            var segunda = executor.submit(() -> depoisDaBarreira(inicio, () -> comandaService.adicionarItem(
                    COMANDA_ID, new AdicionarItemComandaRequest(1L, 1, null))));
            cancelamento = primeira.get(15, TimeUnit.SECONDS);
            adicao = segunda.get(15, TimeUnit.SECONDS);
        }

        // O cancelamento sempre vence (com ou sem itens); a adição só vale se ocorreu antes.
        ComandaDetalhadaResponse cancelada = assertInstanceOf(ComandaDetalhadaResponse.class, cancelamento);
        int itensNoBanco = consultarInteiro("SELECT count(*) FROM comandavision.itens_comanda WHERE comanda_id = 1");
        if (adicao instanceof RuntimeException erro) {
            assertInstanceOf(ComandaNaoEstaAbertaException.class, erro);
            assertEquals(1, itensNoBanco);
        } else {
            assertEquals(2, itensNoBanco);
        }
        // A resposta do cancelamento enxerga exatamente os itens gravados.
        assertEquals(itensNoBanco, cancelada.itens().size());
        assertEquals("CANCELADA", consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 1"));
    }

    // Cada mutação precisa esperar a trava da comanda e reler o status depois dela.
    // Outra sessão segura a linha com FOR NO KEY UPDATE (não conflita com o FOR KEY SHARE
    // das FKs de itens), cancela e confirma: sem findByIdForUpdate a mutação passaria direto.

    @Test
    void adicionarItemEsperaTravaEEnxergaCancelamentoConcorrente() throws Exception {
        assertEsperaTravaERecusaAposCancelamento(() -> comandaService.adicionarItem(
                COMANDA_ID, new AdicionarItemComandaRequest(1L, 1, null)));
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.itens_comanda"));
    }

    @Test
    void atualizarItemEsperaTravaEEnxergaCancelamentoConcorrente() throws Exception {
        assertEsperaTravaERecusaAposCancelamento(() -> comandaService.atualizarItem(
                COMANDA_ID, ITEM_ID, new AtualizarItemComandaRequest(9, "alterado")));
        assertEquals(2, consultarInteiro("SELECT quantidade FROM comandavision.itens_comanda WHERE id = 1"));
    }

    @Test
    void removerItemEsperaTravaEEnxergaCancelamentoConcorrente() throws Exception {
        assertEsperaTravaERecusaAposCancelamento(() -> {
            comandaService.removerItem(COMANDA_ID, ITEM_ID);
            return null;
        });
        assertEquals(1, consultarInteiro("SELECT count(*) FROM comandavision.itens_comanda"));
    }

    @Test
    void fecharEsperaTravaEEnxergaCancelamentoConcorrente() throws Exception {
        assertEsperaTravaERecusaAposCancelamento(() -> comandaService.fechar(COMANDA_ID));
    }

    @Test
    void cancelarEsperaTravaEEnxergaCancelamentoConcorrente() throws Exception {
        assertEsperaTravaERecusaAposCancelamento(() -> comandaService.cancelar(
                COMANDA_ID, new CancelarComandaRequest("Segundo cancelamento"), AUTOR));
        assertEquals("Cancelada por outra sessão", consultarTexto(
                "SELECT motivo_cancelamento FROM comandavision.comandas WHERE id = 1"));
    }

    private void assertEsperaTravaERecusaAposCancelamento(Callable<?> mutacao) throws Exception {
        // A conexão é declarada por último para fechar primeiro: se uma asserção falhar,
        // o rollback libera a trava antes de o executor aguardar a tarefa pendente.
        try (var executor = Executors.newSingleThreadExecutor();
                Connection outraSessao = dataSource.getConnection()) {
            outraSessao.setAutoCommit(false);
            try (var comando = outraSessao.createStatement()) {
                comando.execute("SELECT id FROM comandavision.comandas WHERE id = 1 FOR NO KEY UPDATE");
            }

            var resultado = executor.submit(() -> {
                try {
                    return mutacao.call();
                } catch (RuntimeException exception) {
                    return exception;
                }
            });

            Thread.sleep(ESPERA_TRAVA_MS);
            assertFalse(resultado.isDone(), "A mutação deveria aguardar a trava da comanda");

            try (var comando = outraSessao.createStatement()) {
                comando.execute("UPDATE comandavision.comandas SET status = 'CANCELADA', "
                        + "fechada_em = CURRENT_TIMESTAMP, cancelada_por = '" + AUTOR + "', "
                        + "motivo_cancelamento = 'Cancelada por outra sessão', "
                        + "cancelada_em = CURRENT_TIMESTAMP WHERE id = 1");
            }
            outraSessao.commit();

            assertInstanceOf(ComandaNaoEstaAbertaException.class, resultado.get(15, TimeUnit.SECONDS));
        }
        assertEquals("CANCELADA", consultarTexto("SELECT status FROM comandavision.comandas WHERE id = 1"));
    }

    private static Object depoisDaBarreira(CyclicBarrier inicio, Callable<?> operacao) throws Exception {
        inicio.await(5, TimeUnit.SECONDS);
        try {
            return operacao.call();
        } catch (RuntimeException exception) {
            return exception;
        }
    }

    private void executar(String sql) throws SQLException {
        try (var conexao = dataSource.getConnection(); var comando = conexao.createStatement()) {
            comando.execute(sql);
        }
    }

    private int consultarInteiro(String sql) throws SQLException {
        try (var conexao = dataSource.getConnection(); var comando = conexao.createStatement();
                var dados = comando.executeQuery(sql)) {
            assertTrue(dados.next());
            return dados.getInt(1);
        }
    }

    private String consultarTexto(String sql) throws SQLException {
        try (var conexao = dataSource.getConnection(); var comando = conexao.createStatement();
                var dados = comando.executeQuery(sql)) {
            assertTrue(dados.next());
            return dados.getString(1);
        }
    }

    private BigDecimal consultarDecimal(String sql) throws SQLException {
        try (var conexao = dataSource.getConnection(); var comando = conexao.createStatement();
                var dados = comando.executeQuery(sql)) {
            assertTrue(dados.next());
            return dados.getBigDecimal(1);
        }
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackages = {
            "br.com.comandavision.api.comanda",
            "br.com.comandavision.api.produto"
    })
    @Import(ComandaService.class)
    static class Configuracao {
        @Bean
        DataSource dataSource() throws Exception {
            String url = System.getenv("COMANDAVISION_TEST_DB_URL");
            if (url == null || !url.matches(
                    "jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/comandavision_test")) {
                throw new IllegalArgumentException("Os testes exigem o banco local descartável comandavision_test");
            }
            var fonte = new DriverManagerDataSource(
                    url,
                    System.getenv().getOrDefault("COMANDAVISION_TEST_DB_USER", "comandavision_test"),
                    System.getenv().getOrDefault("COMANDAVISION_TEST_DB_PASSWORD", ""));
            try (var conexao = fonte.getConnection(); var comando = conexao.createStatement()) {
                conexao.setAutoCommit(false);
                comando.execute("DROP SCHEMA IF EXISTS comandavision CASCADE");
                comando.execute("DROP SCHEMA IF EXISTS auth CASCADE");
                comando.execute("DROP TABLE IF EXISTS public.flyway_schema_history");
                comando.execute("DROP FUNCTION IF EXISTS public.custom_access_token_hook(JSONB)");
                comando.execute("CREATE SCHEMA auth");
                comando.execute("CREATE TABLE auth.users (id UUID PRIMARY KEY)");
                comando.execute("DO $$ BEGIN "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN "
                        + "CREATE ROLE anon NOLOGIN; END IF; "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN "
                        + "CREATE ROLE authenticated NOLOGIN; END IF; "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'supabase_auth_admin') THEN "
                        + "CREATE ROLE supabase_auth_admin NOLOGIN; END IF; "
                        + "END $$");
                conexao.commit();
            }
            Flyway.configure()
                    .dataSource(fonte)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            return fonte;
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            var fabrica = new LocalContainerEntityManagerFactoryBean();
            fabrica.setDataSource(dataSource);
            fabrica.setPackagesToScan("br.com.comandavision.api");
            fabrica.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            fabrica.setJpaPropertyMap(Map.of(
                    "hibernate.default_schema", "comandavision",
                    "hibernate.hbm2ddl.auto", "none"));
            return fabrica;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory fabrica) {
            return new JpaTransactionManager(fabrica);
        }
    }
}
