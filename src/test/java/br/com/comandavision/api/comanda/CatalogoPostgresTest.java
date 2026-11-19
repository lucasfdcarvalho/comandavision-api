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


@EnabledIfEnvironmentVariable(named="COMANDAVISION_TEST_DB_URL", matches="jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/comandavision_test")
@SpringJUnitConfig(CatalogoPostgresTest.Configuracao.class)
class CatalogoPostgresTest {
 @Autowired DataSource dataSource;
 @Autowired br.com.comandavision.api.produto.ProdutoService produtos;
 @Autowired br.com.comandavision.api.categoria.CategoriaService categorias;
 void sql(String sql) throws Exception { try(var c=dataSource.getConnection();var s=c.createStatement()){s.execute(sql);} }
 int count(String sql) throws Exception {try(var c=dataSource.getConnection();var s=c.createStatement();var r=s.executeQuery(sql)){r.next();return r.getInt(1);}}
 @BeforeEach void seed() throws Exception {
  sql("TRUNCATE comandavision.cobrancas_pix, comandavision.pagamentos, comandavision.itens_comanda, comandavision.comandas, comandavision.produtos, comandavision.categorias RESTART IDENTITY");
  sql("INSERT INTO comandavision.categorias(nome) VALUES ('Bebidas'),('Vazia'),('Outra')");
  sql("INSERT INTO comandavision.produtos(categoria_id,nome,preco,ativo) VALUES (1,'Cafe',10,true),(1,'Cafe frio',10,false),(3,'Suco',10,true),(1,'100% puro',10,true)");
  sql("INSERT INTO comandavision.comandas(identificacao) VALUES ('Teste')");
 }
 @Test void filtrosPaginacaoContagensEContratos() {
  var p=produtos.listarPaginados(0,1,"cafe",null,1L);
  assertEquals(2,p.getTotalElements());assertEquals(2,p.getTotalPages());assertEquals("Cafe",p.getContent().getFirst().nome());
  assertTrue(p.getContent().getFirst().exclusaoPermitida());
  assertEquals("Cafe frio",produtos.listarPaginados(1,1,"cafe",null,1L).getContent().getFirst().nome());
  assertEquals(1,produtos.listarPaginados(0,20,"cafe",true,1L).getTotalElements());
  assertEquals(1,produtos.listarPaginados(0,20,"%",null,null).getTotalElements());
  assertEquals(0,produtos.listarPaginados(0,20,"_",null,null).getTotalElements());
  assertEquals(4,produtos.listar().size());
  assertEquals(Map.of("1",3L,"2",0L,"3",1L),categorias.contagens());
 }
 @Test void categoriaVaziaExcluiMasInativaVinculadaBloqueia() throws Exception {
  categorias.excluir(2L);
  sql("UPDATE comandavision.produtos SET ativo=false WHERE categoria_id=1");
  assertThrows(br.com.comandavision.api.produto.CatalogoConflitoException.class,()->categorias.excluir(1L));
  assertEquals(1,count("SELECT count(*) FROM comandavision.categorias WHERE id=1"));
 }
 @Test void produtoNovoSemUsoPodeExcluir() throws Exception {
  produtos.excluir(1L);
  assertEquals(0,count("SELECT count(*) FROM comandavision.produtos WHERE id=1"));
 }
 @Test void fechamentoPreservaHistoricoMesmoRemovendoItem() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");
  sql("UPDATE comandavision.comandas SET status='FECHADA' WHERE id=1");
  sql("DELETE FROM comandavision.itens_comanda");
  assertFalse(produtos.buscarPorId(1L).exclusaoPermitida());
  assertThrows(br.com.comandavision.api.produto.CatalogoConflitoException.class,()->produtos.excluir(1L));
  assertThrows(SQLException.class,()->sql("UPDATE comandavision.produtos SET historico_protegido=false WHERE id=1"));
  assertThrows(SQLException.class,()->sql("DELETE FROM comandavision.produtos WHERE id=1"));
 }
 @Test void insercaoConcorrenteImpedeExclusao() throws Exception {
  try(var c=dataSource.getConnection();var pool=Executors.newSingleThreadExecutor()){
   c.setAutoCommit(false);
   try(var st=c.createStatement()){st.execute("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");}
   var future=pool.submit(()->{try{produtos.excluir(1L);return null;}catch(RuntimeException e){return e;}});
   Thread.sleep(500);assertFalse(future.isDone());c.commit();
   assertInstanceOf(br.com.comandavision.api.produto.CatalogoConflitoException.class,future.get(10,TimeUnit.SECONDS));
  }
  assertEquals(1,count("SELECT count(*) FROM comandavision.itens_comanda WHERE produto_id=1"));
 }
 @Test void exclusaoConcorrenteImpedeInsercaoOrfa() throws Exception {
  try(var c=dataSource.getConnection();var pool=Executors.newSingleThreadExecutor()){
   c.setAutoCommit(false);
   try(var st=c.createStatement()){st.execute("DELETE FROM comandavision.produtos WHERE id=1 AND historico_protegido=false");}
   var future=pool.submit(()->{try{sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");return null;}catch(Exception e){return e;}});
   Thread.sleep(500);assertFalse(future.isDone());c.commit();
   assertInstanceOf(SQLException.class,future.get(10,TimeUnit.SECONDS));
  }
  assertEquals(0,count("SELECT count(*) FROM comandavision.itens_comanda"));
 }
 @Test void remocaoTemporariaLiberaSomenteSemOutrosVinculos() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,2,10),(1,1,1,10)");
  assertFalse(produtos.buscarPorId(1L).exclusaoPermitida());
  sql("DELETE FROM comandavision.itens_comanda WHERE id=1");
  assertFalse(produtos.buscarPorId(1L).exclusaoPermitida());
  sql("DELETE FROM comandavision.itens_comanda WHERE id=2");
  assertTrue(produtos.buscarPorId(1L).exclusaoPermitida());produtos.excluir(1L);
 }
 @Test void cancelamentoEReaberturaNuncaLimpamHistorico() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");
  sql("UPDATE comandavision.comandas SET status='CANCELADA',cancelada_por='11111111-1111-4111-8111-111111111111',motivo_cancelamento='Teste',cancelada_em=now() WHERE id=1");
  assertThrows(SQLException.class,()->sql("UPDATE comandavision.comandas SET status='ABERTA',catalogo_historico=false WHERE id=1"));
  sql("DELETE FROM comandavision.itens_comanda");
  assertFalse(produtos.buscarPorId(1L).exclusaoPermitida());
 }
 @Test void pagamentoRemovidoNaoLimpaHistorico() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");
  sql("INSERT INTO comandavision.pagamentos(comanda_id,forma,valor) VALUES(1,'DINHEIRO',10)");
  sql("DELETE FROM comandavision.pagamentos; DELETE FROM comandavision.itens_comanda");
  assertFalse(produtos.buscarPorId(1L).exclusaoPermitida());
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,3,1,10); DELETE FROM comandavision.itens_comanda");
  assertFalse(produtos.buscarPorId(3L).exclusaoPermitida());
 }
 @Test void remocaoConcorrenteLiberaDepoisDoCommit() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");
  try(var c=dataSource.getConnection();var pool=Executors.newSingleThreadExecutor()){
   c.setAutoCommit(false);try(var st=c.createStatement()){st.execute("DELETE FROM comandavision.itens_comanda");}
   var future=pool.submit(()->{try{produtos.excluir(1L);return null;}catch(RuntimeException e){return e;}});
   assertInstanceOf(br.com.comandavision.api.produto.CatalogoConflitoException.class,future.get(10,TimeUnit.SECONDS));
   c.commit();produtos.excluir(1L);
  }
 }
 @Test void fechamentoAntesDaRemocaoPreservaProtecao() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10)");
  try(var c=dataSource.getConnection();var pool=Executors.newSingleThreadExecutor()){
   c.setAutoCommit(false);try(var st=c.createStatement()){st.execute("UPDATE comandavision.comandas SET status='FECHADA' WHERE id=1");}
   var future=pool.submit(()->{sql("DELETE FROM comandavision.itens_comanda");return true;});
   Thread.sleep(300);assertFalse(future.isDone());c.commit();assertTrue(future.get(10,TimeUnit.SECONDS));
  }
  assertFalse(produtos.buscarPorId(1L).exclusaoPermitida());
 }
 @Test void remocaoAntesDoFechamentoNaoCriaHistoricoDoProdutoRemovido() throws Exception {
  sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,1,10),(1,3,1,10)");
  try(var c=dataSource.getConnection();var pool=Executors.newSingleThreadExecutor()){
   c.setAutoCommit(false);try(var st=c.createStatement()){st.execute("DELETE FROM comandavision.itens_comanda WHERE produto_id=1");}
   var future=pool.submit(()->{sql("UPDATE comandavision.comandas SET status='FECHADA' WHERE id=1");return true;});
   Thread.sleep(300);assertFalse(future.isDone());c.commit();assertTrue(future.get(10,TimeUnit.SECONDS));
  }
  assertTrue(produtos.buscarPorId(1L).exclusaoPermitida());assertFalse(produtos.buscarPorId(3L).exclusaoPermitida());
 }
    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackages = {
            "br.com.comandavision.api.comanda",
            "br.com.comandavision.api.produto", "br.com.comandavision.api.categoria"
    })
    @Import({ComandaService.class, br.com.comandavision.api.produto.ProdutoService.class, br.com.comandavision.api.categoria.CategoriaService.class})
    static class Configuracao {
        @Bean
        DataSource dataSource() throws Exception {
            String url = System.getenv("COMANDAVISION_TEST_DB_URL");
            if (url == null || !url.matches(
                    "jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/comandavision_test")) {
                throw new IllegalArgumentException("Os testes exigem o banco local descartÃƒÆ’Ã‚Â¡vel comandavision_test");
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
            Flyway.configure().dataSource(fonte).locations("classpath:db/migration").target("12").load().migrate();
            try (var c=fonte.getConnection(); var st=c.createStatement()) {
                st.execute("INSERT INTO comandavision.categorias (nome) VALUES ('Legado')");
                st.execute("INSERT INTO comandavision.produtos (categoria_id,nome,preco) VALUES (1,'Legado',1)");
            }
            Flyway.configure().dataSource(fonte).locations("classpath:db/migration").target("13").load().migrate();
            try (var c=fonte.getConnection(); var st=c.createStatement()) {
                st.execute("INSERT INTO comandavision.produtos(categoria_id,nome,preco) VALUES(1,'Uso V13 removido',1); INSERT INTO comandavision.comandas(identificacao) VALUES('Antiga'); INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,2,1,1); DELETE FROM comandavision.itens_comanda");
            }
            Flyway.configure()
                    .dataSource(fonte)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            try (var c=fonte.getConnection(); var st=c.createStatement(); var rs=st.executeQuery("SELECT historico_protegido FROM comandavision.produtos WHERE id=2")) {
                if (!rs.next() || !rs.getBoolean(1)) throw new IllegalStateException("V13 nao protegeu produto legado");
            }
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
