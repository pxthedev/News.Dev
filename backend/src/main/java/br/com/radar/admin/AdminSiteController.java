package br.com.radar.admin;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

/**
 * Configuração pública do painel /admin/: só o necessário para o login com Google pelo Supabase. A
 * chave publicável do Supabase já vai dentro do app; nenhum dado de admin passa por aqui.
 */
@RestController
public class AdminSiteController {
  private final Map<String, String> config;

  public AdminSiteController(
      @Value("${radar.supabase.url:}") String url,
      @Value("${radar.supabase.publishable-key:}") String key) {
    this.config = Map.of("supabaseUrl", url, "supabaseKey", key);
  }

  @GetMapping("/admin/config.json")
  Map<String, String> config() {
    return config;
  }
}
