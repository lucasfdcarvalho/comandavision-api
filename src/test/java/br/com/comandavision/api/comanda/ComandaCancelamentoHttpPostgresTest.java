package br.com.comandavision.api.comanda;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.ObjectMapper;

/** Real loopback HTTP -> security filter -> controller -> transaction -> PostgreSQL. */
@EnabledIfEnvironmentVariable(named="COMANDAVISION_TEST_DB_URL", matches="jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/comandavision_test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ComandaCancelamentoHttpPostgresTest {
    static final String EMPLOYEE="00000000-0000-0000-0000-000000000011";
    static final String OWNER="00000000-0000-0000-0000-000000000022";
    ConfigurableApplicationContext app;
    DataSource db;
    String base;
    final HttpClient client=HttpClient.newHttpClient();
    final ObjectMapper json=new ObjectMapper();
    @BeforeAll void start() {
        app=CancelamentoHttpFixture.application(0).run();
        assertEquals("127.0.0.1", app.getEnvironment().getProperty("server.address"));
        assertEquals("optional:classpath:/cancel-fixture-only.properties", app.getEnvironment().getProperty("spring.config.location"));
        db=app.getBean(DataSource.class);
        base="http://127.0.0.1:"+((WebServerApplicationContext)app).getWebServer().getPort();
    }
    @AfterAll void stop(){ if(app!=null)app.close(); }
    @BeforeEach void seed() throws Exception {
        sql("TRUNCATE comandavision.cobrancas_pix, comandavision.pagamentos, comandavision.itens_comanda, comandavision.comandas, comandavision.produtos, comandavision.categorias RESTART IDENTITY");
        sql("INSERT INTO comandavision.categorias(nome) VALUES ('Fixture')");
        sql("INSERT INTO comandavision.produtos(categoria_id,nome,preco) VALUES (1,'Produto sintetico',10)");
        sql("INSERT INTO comandavision.comandas(identificacao) VALUES ('Mesa fixture')");
        sql("INSERT INTO comandavision.itens_comanda(comanda_id,produto_id,quantidade,preco_unitario) VALUES(1,1,2,10)");
    }
    void sql(String sql)throws Exception{try(var c=db.getConnection();var s=c.createStatement()){s.execute(sql);}}
    static String token(String subject,String role,long expiry)throws Exception{
        var enc=Base64.getUrlEncoder().withoutPadding();
        String head=enc.encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8));
        String payload=enc.encodeToString(("{\"sub\":\""+subject+"\",\"user_role\":\""+role+"\",\"iat\":"+(Instant.now().getEpochSecond()-300)+",\"exp\":"+expiry+"}").getBytes(StandardCharsets.UTF_8));
        var mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(CancelamentoHttpFixture.TEST_KEY.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        String value=head+"."+payload;
        return value+"."+enc.encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }
    String employee()throws Exception{return token(EMPLOYEE,"FUNCIONARIO",Instant.now().getEpochSecond()+3600);}
    String owner()throws Exception{return token(OWNER,"DONO",Instant.now().getEpochSecond()+3600);}
    HttpResponse<String> request(String method,String path,String body,String token)throws Exception{
        var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(java.time.Duration.ofSeconds(15));
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(body!=null)b.header("Content-Type","application/json");
        b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
        return client.send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> cancel(String body,String token)throws Exception{return request("PATCH","/api/comandas/1/cancelar-com-motivo",body,token);}
    @Test void authenticatesRealSignedTokensAndEnforcesRoles()throws Exception{
        String body="{\"motivo\":\"Aberta por engano\"}";
        assertEquals(401,cancel(body,null).statusCode());
        assertEquals(401,cancel(body,"invalid-token").statusCode());
        String valid=employee();
        int signatureStart=valid.lastIndexOf('.')+1;
        String tampered=valid.substring(0,signatureStart)+(valid.charAt(signatureStart)=='A'?'B':'A')+valid.substring(signatureStart+1);
        assertEquals(401,cancel(body,tampered).statusCode());
        assertEquals(401,cancel(body,token(EMPLOYEE,"FUNCIONARIO",Instant.now().getEpochSecond()-600)).statusCode());
        assertEquals(403,cancel(body,token(EMPLOYEE,"OUTRO",Instant.now().getEpochSecond()+3600)).statusCode());
        var ok=cancel(body,employee()); assertEquals(200,ok.statusCode(),ok.body());
        assertEquals(EMPLOYEE,json.readTree(ok.body()).get("canceladaPor").asText());
        assertEquals("CANCELADA",json.readTree(request("GET","/api/comandas/1",null,owner()).body()).get("status").asText());
    }
    @Test void validatesBoundariesAndIgnoresForgedActorThenPreservesHistory()throws Exception{
        for(String body:new String[]{"{}","{\"motivo\":null}","{\"motivo\":\"   \"}","{\"motivo\":\" ab \"}","{\"motivo\":\""+"a".repeat(501)+"\"}"})
            assertEquals(400,cancel(body,owner()).statusCode(),body);
        assertEquals(400,cancel(null,owner()).statusCode());
        assertEquals(400,cancel("{\"motivo\":\"\u00a0\u00a0\u00a0\"}",owner()).statusCode());
        assertEquals(400,cancel("{\"motivo\":\"\ufeff\ufeff\ufeff\"}",owner()).statusCode());
        var ok=cancel("{\"motivo\":\"  "+"a".repeat(500)+"  \"}",owner());
        assertEquals(200,ok.statusCode(),ok.body());
        var details=json.readTree(request("GET","/api/comandas/1",null,employee()).body());
        assertEquals(OWNER,details.get("canceladaPor").asText());
        assertEquals(500,details.get("motivoCancelamento").asText().length());
        assertEquals(1,details.get("itens").size());
        assertEquals(20.0,details.get("total").asDouble());
        assertFalse(details.get("canceladaEm").isNull());
        assertEquals(409,cancel("{\"motivo\":\"Outro motivo\"}",employee()).statusCode());
        sql("INSERT INTO comandavision.comandas(identificacao) VALUES ('Vazia fixture')");
        var min=request("PATCH","/api/comandas/2/cancelar-com-motivo","{\"motivo\":\" abc \",\"canceladaPor\":\""+OWNER+"\"}",employee());
        assertEquals(200,min.statusCode(),min.body());
        assertEquals(EMPLOYEE,json.readTree(min.body()).get("canceladaPor").asText());
    }
    @Test void refusesAllNormalMutationsAfterCancel()throws Exception{
        assertEquals(200,cancel("{\"motivo\":\"Aberta por engano\"}",employee()).statusCode());
        assertEquals(409,request("POST","/api/comandas/1/itens","{\"produtoId\":1,\"quantidade\":1}",employee()).statusCode());
        assertEquals(409,request("PUT","/api/comandas/1/itens/1","{\"quantidade\":3}",employee()).statusCode());
        assertEquals(409,request("DELETE","/api/comandas/1/itens/1",null,employee()).statusCode());
        assertEquals(409,request("PATCH","/api/comandas/1/fechar",null,employee()).statusCode());
        var payment=request("POST","/api/comandas/1/pagamentos","{\"forma\":\"DINHEIRO\",\"valor\":10}",owner());
        assertEquals(409,payment.statusCode(),payment.body());
        assertEquals(0,json.readTree(request("GET","/api/comandas/1/pagamentos",null,owner()).body()).size());
    }
    @Test void blocksPaymentsInEveryStateAndExpiredPixWithoutSideEffects()throws Exception{
        for(String state:new String[]{"PENDENTE","CONFIRMADO","CANCELADO","ESTORNADO"}){
            seed();
            sql("INSERT INTO comandavision.pagamentos(comanda_id,forma,status,valor,pago_em) VALUES(1,'PIX','"+state+"',5,"+((state.equals("CONFIRMADO")||state.equals("ESTORNADO"))?"CURRENT_TIMESTAMP":"NULL")+")");
            sql("INSERT INTO comandavision.cobrancas_pix(pagamento_id,pedido_mercado_pago,qr_code,qr_code_base64,expira_em) VALUES(1,'fixture','fake','fake',CURRENT_TIMESTAMP-INTERVAL '1 day')");
            var no=cancel("{\"motivo\":\"Aberta por engano\"}",employee());
            assertEquals(409,no.statusCode(),state+no.body());
            assertEquals("ABERTA",json.readTree(request("GET","/api/comandas/1",null,owner()).body()).get("status").asText());
            assertEquals(state,json.readTree(request("GET","/api/comandas/1/pagamentos",null,owner()).body()).get(0).get("status").asText());
        }
    }
    @Test void concurrentHttpCancelAndCloseNeverBothSucceed()throws Exception{
        String t=employee();
        for(int iteration=0;iteration<10;iteration++){
            seed();
            var barrier=new CyclicBarrier(2);
            try(var pool=Executors.newFixedThreadPool(2)){
                var a=pool.submit(()->{barrier.await();return cancel("{\"motivo\":\"Aberta por engano\"}",t).statusCode();});
                var b=pool.submit(()->{barrier.await();return request("PATCH","/api/comandas/1/fechar",null,t).statusCode();});
                int x=a.get(20,TimeUnit.SECONDS),y=b.get(20,TimeUnit.SECONDS);
                assertTrue((x==200&&y==409)||(x==409&&y==200),x+"/"+y);
                var d=json.readTree(request("GET","/api/comandas/1",null,t).body());
                assertEquals(x==200?"CANCELADA":"FECHADA",d.get("status").asText());
                assertEquals(1,d.get("itens").size());
                assertEquals(20.0,d.get("total").asDouble());
            }
        }
    }
    @Test void legacyOwnerWithoutBodyIsAuditedAndEmployeeIsDenied() throws Exception {
        assertEquals(401, request("PATCH", "/api/comandas/1/cancelar", null, null).statusCode());
        assertEquals(403, request("PATCH", "/api/comandas/1/cancelar", null, employee()).statusCode());
        assertEquals(403, request("PATCH", "/api/comandas/1/cancelar", "{\"motivo\":\"Valido\"}", employee()).statusCode());
        var result = request("PATCH", "/api/comandas/1/cancelar", null, owner());
        assertEquals(200, result.statusCode(), result.body());
        var record = json.readTree(result.body());
        assertEquals(OWNER, record.get("canceladaPor").asText());
        assertEquals("Motivo não coletado pelo aplicativo legado", record.get("motivoCancelamento").asText());
        assertFalse(record.get("canceladaEm").isNull());
        assertEquals(1, record.get("itens").size());
    }
    @Test void legacyRejectsInvalidBodyAndPreservesFinancialRestrictions() throws Exception {
        assertEquals(400, request("PATCH", "/api/comandas/1/cancelar", "{}", owner()).statusCode());
        sql("INSERT INTO comandavision.pagamentos(comanda_id,forma,status,valor) VALUES(1,'PIX','PENDENTE',5)");
        assertEquals(409, request("PATCH", "/api/comandas/1/cancelar", null, owner()).statusCode());
        assertEquals("ABERTA", json.readTree(request("GET", "/api/comandas/1", null, owner()).body()).get("status").asText());
    }

}