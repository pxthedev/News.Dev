package br.com.radar.content;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cache curto dos agregados de conteúdo (home, tópicos, Explorar, destaque). Eles são iguais para
 * todos os leitores e varrem a semana de matérias a cada chamada; com muitos leitores ao mesmo
 * tempo, uma única consulta atende todos dentro da janela. Pedidos simultâneos da mesma chave
 * esperam a mesma consulta em vez de repeti-la. Salvar ou apagar matéria limpa o cache.
 *
 * <p>{@code radar.cache.content-seconds=0} desliga o cache.
 */
@Component
public class ContentCache {
  private final Cache<String, Optional<Object>> cache;

  public ContentCache(@Value("${radar.cache.content-seconds:60}") long seconds) {
    cache =
        seconds <= 0
            ? null
            : Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(seconds))
                .maximumSize(2_000)
                .build();
  }

  @SuppressWarnings("unchecked")
  public <T> T get(String key, Supplier<T> loader) {
    if (cache == null) return loader.get();
    return (T) cache.get(key, k -> Optional.ofNullable(loader.get())).orElse(null);
  }

  public void invalidateAll() {
    if (cache != null) cache.invalidateAll();
  }
}
