package br.com.tst.security;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
class AttemptLimiterTest {
 @Test void contasDiferentesNaMesmaRede() {
  var limite=new AttemptLimiter(); for(int i=0;i<10;i++)limite.checkLogin("proxy","123.456.789-01");
  assertEquals(HttpStatus.TOO_MANY_REQUESTS,assertThrows(ResponseStatusException.class,()->limite.checkLogin("proxy","12345678901")).getStatusCode());
  assertDoesNotThrow(()->limite.checkLogin("proxy","98765432100"));
 }
 @Test void sucessoLimpaLimiteDaConta() {
  var limite=new AttemptLimiter(); for(int i=0;i<10;i++)limite.checkLogin("proxy","teste@example.com");
  limite.loginConcluido("TESTE@example.com"); assertDoesNotThrow(()->limite.checkLogin("proxy","teste@example.com"));
 }
 @Test void limiteDeRedePermanece() {
  var limite=new AttemptLimiter(); for(int i=0;i<200;i++)limite.checkLogin("proxy","pessoa"+i+"@example.com");
  assertEquals(HttpStatus.TOO_MANY_REQUESTS,assertThrows(ResponseStatusException.class,()->limite.checkLogin("proxy","outra@example.com")).getStatusCode());
 }
}
