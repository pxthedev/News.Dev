package br.com.radar.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serve a versão web (PWA) do app em /app/, no mesmo endereço da API.
 *
 * <p>Os arquivos ficam numa pasta ao lado do jar (radar.web.dir, padrão ./web), gerada por flutter
 * build web --base-href /app/. Sem a pasta, /app/ responde 404 e a API segue igual.
 */
@Configuration
public class WebAppConfig implements WebMvcConfigurer {
  private final String dir;

  public WebAppConfig(@Value("${radar.web.dir:./web}") String dir) {
    this.dir = dir.endsWith("/") ? dir : dir + "/";
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    // Os arquivos do Flutter não têm hash no nome: o navegador sempre confere se mudaram.
    registry
        .addResourceHandler("/app/**")
        .addResourceLocations("file:" + dir)
        .setCacheControl(CacheControl.noCache());
    // Painel de administração (página estática dentro do jar; os dados exigem conta ADMIN).
    registry
        .addResourceHandler("/admin/**")
        .addResourceLocations("classpath:/admin-site/")
        .setCacheControl(CacheControl.noCache());
  }

  @Override
  public void addViewControllers(ViewControllerRegistry registry) {
    registry.addViewController("/app/").setViewName("forward:/app/index.html");
    registry.addRedirectViewController("/app", "/app/");
    registry.addViewController("/admin/").setViewName("forward:/admin/index.html");
    registry.addRedirectViewController("/admin", "/admin/");
  }
}
