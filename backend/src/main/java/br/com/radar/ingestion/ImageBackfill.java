package br.com.radar.ingestion;

import br.com.radar.content.ContentModels.Article;
import br.com.radar.content.ContentRepository;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Busca a imagem de capa (og:image) das matérias importadas antes da coleta de imagens ou cuja
 * coleta não achou foto. Cada matéria é visitada uma vez; poucas por rodada para não sobrecarregar
 * os sites dos veículos.
 */
@Component
@ConditionalOnProperty(name = "radar.ingestion.enabled", havingValue = "true")
public class ImageBackfill {
  private static final Logger LOG = LoggerFactory.getLogger(ImageBackfill.class);
  private static final int BATCH = 20;
  private static final Duration MAX_AGE = Duration.ofDays(7);

  private final ContentRepository articles;
  private final RssFetcher fetcher;

  public ImageBackfill(ContentRepository articles, RssFetcher fetcher) {
    this.articles = articles;
    this.fetcher = fetcher;
  }

  @Scheduled(
      fixedDelayString = "${radar.ingestion.image-backfill-ms:120000}",
      initialDelayString = "${radar.ingestion.image-backfill-initial-ms:75000}")
  public void run() {
    int found = 0;
    int missing = 0;
    for (Article article : articles.imageBacklog(BATCH, MAX_AGE)) {
      var cover = ArticleImages.Cover.NONE;
      // Matérias editoriais ficam como o editor publicou; só as importadas ganham foto.
      if (article.imageUrl() == null
          && article.id().startsWith("rss-")
          && !article.sources().isEmpty()) {
        try {
          cover = fetcher.page(article.sources().getFirst().url()).cover(List.of());
        } catch (Exception e) {
          cover = ArticleImages.Cover.NONE;
        }
        if (cover.url() != null) found++;
        else missing++;
      }
      try {
        articles.fillImage(article.id(), cover.url(), cover.fallback());
      } catch (Exception e) {
        LOG.warn("Imagem de capa: falha ao gravar {}", article.id(), e);
      }
    }
    if (found + missing > 0) LOG.info("Imagens de capa: {} achadas, {} sem foto", found, missing);
  }
}
