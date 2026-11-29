package br.com.tst.security;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
@Component
public class AttemptLimiter {
 private record Window(long start,int count){}
 private final Map<String,Window> windows=new HashMap<>();
 public synchronized void check(String key){ check(key,10); }
 public synchronized void checkLogin(String endereco,String identificador){
  check("login-rede:"+endereco,200);
  check("login-conta:"+chaveConta(identificador),10);
 }
 public synchronized void loginConcluido(String identificador){windows.remove("login-conta:"+chaveConta(identificador));}
 private String chaveConta(String identificador){String normalizado=identificador.trim().toLowerCase(java.util.Locale.ROOT);if(!normalizado.contains("@"))normalizado=normalizado.replaceAll("\\D","");return TokenService.hash(normalizado);}
 private void check(String key,int limite){long now=System.currentTimeMillis();windows.entrySet().removeIf(e->now-e.getValue().start()>900000);if(windows.size()>10000)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
 var w=windows.getOrDefault(key,new Window(now,0));if(w.count()>=limite)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Aguarde antes de tentar novamente.");windows.put(key,new Window(w.start(),w.count()+1));}
}
