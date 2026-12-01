package br.com.radar.ingestion;

import static org.assertj.core.api.Assertions.*;

import com.rometools.rome.feed.synd.SyndEntry;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ArticleImagesTest {
  private static final URI PAGE = URI.create("https://www.cnnbrasil.com.br/tecnologia/materia/");

  private static SyndEntry item(String body) throws Exception {
    String xml =
        "<rss version='2.0' xmlns:media='http://search.yahoo.com/mrss/'><channel><title>T</title>"
            + "<link>https://example.com</link><description>F</description><item><title>Notícia"
            + "</title><link>https://g1.globo.com/a.ghtml</link>"
            + body
            + "</item></channel></rss>";
    return RssFetcher.parse(xml.getBytes(StandardCharsets.UTF_8)).getFirst();
  }

  @Test
  void readsOgImageInAnyAttributeOrderAndUnescapesIt() {
    String html =
        "<html><head><meta name='twitter:image' content='https://cdn.example.com/tw.jpg'>"
            + "<meta content=\"https://admin.cnnbrasil.com.br/uploads/foto.jpeg?w=1200&amp;h=630\""
            + " property=\"og:image\"/></head><body><img src='/outra.jpg'></body></html>";
    assertThat(ArticleImages.fromPage(html, PAGE))
        .startsWith("https://admin.cnnbrasil.com.br/uploads/foto.jpeg?w=1200&h=630");
  }

  @Test
  void resolvesRelativeAddressesAndUpgradesToHttps() {
    assertThat(
            ArticleImages.fromPage(
                "<head><meta property='og:image' content='/fotos/capa.jpg'></head>", PAGE))
        .startsWith("https://www.cnnbrasil.com.br/fotos/capa.jpg");
    assertThat(
            ArticleImages.fromPage(
                "<head><meta property='og:image' content='//img.example.com/a.jpg'></head>", PAGE))
        .startsWith("https://img.example.com/a.jpg");
    assertThat(
            ArticleImages.fromPage(
                "<head><meta property='og:image' content='http://img.example.com/a.jpg'></head>",
                PAGE))
        .startsWith("https://img.example.com/a.jpg");
  }

  @Test
  void skipsSiteLogosAndFallsBackToTheNextTag() {
    String html =
        "<head><meta property='og:image' content='https://site.com/static/logo.png'>"
            + "<meta name='twitter:image' content='https://site.com/fotos/materia.webp'></head>";
    assertThat(ArticleImages.fromPage(html, PAGE))
        .startsWith("https://site.com/fotos/materia.webp");
    assertThat(ArticleImages.fromPage("<head><title>Sem foto</title></head>", PAGE)).isEmpty();
  }

  @Test
  void prefersMediaRssImagesAndIgnoresVideos() throws Exception {
    var entry =
        item(
            "<media:content url='https://cdn.example.com/v.mp4' medium='video'/>"
                + "<media:content url='https://cdn.example.com/foto.jpg' medium='image'/>"
                + "<description><![CDATA[<img src='https://cdn.example.com/outra.jpg'>]]>"
                + "</description>");
    assertThat(ArticleImages.fromEntry(entry, URI.create(entry.getLink())))
        .startsWith("https://cdn.example.com/foto.jpg");
    var thumbnail = item("<media:thumbnail url='https://cdn.example.com/mini.jpg'/>");
    assertThat(ArticleImages.fromEntry(thumbnail, URI.create(thumbnail.getLink())))
        .startsWith("https://cdn.example.com/mini.jpg");
  }

  @Test
  void usesImageEnclosures() throws Exception {
    var entry =
        item("<enclosure url='https://cdn.example.com/capa.jpg' length='1' type='image/jpeg'/>");
    assertThat(ArticleImages.fromEntry(entry, URI.create(entry.getLink())))
        .startsWith("https://cdn.example.com/capa.jpg");
  }

  @Test
  void skipsTheAgencyLogoBeforeThePhotoInTheDescription() throws Exception {
    var entry =
        item(
            "<description><![CDATA[<p><img src='https://cdn.jsdelivr.net/gh/x/logo-agenciabrasil.svg'>"
                + "<img src='https://imagens.ebc.com.br/foto-materia.jpg?itok=a&amp;b=1'></p>]]>"
                + "</description>");
    assertThat(ArticleImages.fromEntry(entry, URI.create(entry.getLink())))
        .startsWith("https://imagens.ebc.com.br/foto-materia.jpg?itok=a&b=1");
  }

  @Test
  void ignoresTrackingPixelsSoThePageImageIsUsedInstead() throws Exception {
    // Agência Brasil: a description só tem o logo e dois pixels de 1×1.
    var entry =
        item(
            "<description><![CDATA[<img src='https://cdn.jsdelivr.net/gh/x/logo-agenciabrasil.svg'>"
                + "<img src='https://agenciabrasil.ebc.com.br/ebc.png?id=1&amp;o=rss'"
                + " style='width:1px; height:1px; display:inline;' />"
                + "<img src='https://cdn.example.com/a.jpg' width='1' height='1'>]]>"
                + "</description>");
    assertThat(ArticleImages.fromEntry(entry, URI.create(entry.getLink()))).isEmpty();
  }

  @Test
  void addsTheMissingSchemeToBareHosts() {
    // Tecnoblog às vezes publica "files.tecnoblog.net/..." sem https://.
    assertThat(
            ArticleImages.normalize(
                "files.tecnoblog.net/wp-content/uploads/2026/11/tv-1060x596.png",
                URI.create("https://tecnoblog.net/noticias/tv/")))
        .contains("https://files.tecnoblog.net/wp-content/uploads/2026/11/tv-1060x596.png");
    assertThat(ArticleImages.normalize("fotos/capa.jpg", URI.create("https://site.com.br/a/")))
        .contains("https://site.com.br/a/fotos/capa.jpg");
  }

  @Test
  void entryWithoutPhotoHasNoImage() throws Exception {
    var entry = item("<description>Só texto.</description>");
    assertThat(ArticleImages.fromEntry(entry, URI.create(entry.getLink()))).isEmpty();
  }

  @Test
  void rejectsAddressesTheAppShouldNotLoad() {
    assertThat(ArticleImages.normalize("data:image/png;base64,AAAA", PAGE)).isEmpty();
    assertThat(ArticleImages.normalize("https://192.168.0.10/a.jpg", null)).isEmpty();
    assertThat(ArticleImages.normalize("https://cdn.example.com:8443/a.jpg", null)).isEmpty();
    assertThat(ArticleImages.normalize("https://user@cdn.example.com/a.jpg", null)).isEmpty();
    assertThat(ArticleImages.normalize("https://secure.gravatar.com/avatar/x.jpg", null)).isEmpty();
    assertThat(ArticleImages.normalize("https://cdn.example.com/pixel.gif", null)).isEmpty();
    assertThat(ArticleImages.normalize("ftp://cdn.example.com/a.jpg", null)).isEmpty();
    assertThat(ArticleImages.normalize("https://cdn.example.com/silicon-valley.jpg", null))
        .contains("https://cdn.example.com/silicon-valley.jpg");
    // Drupal (Agência Brasil) guarda as fotos em /sites/default/files/.
    String ebc =
        "https://imagens.ebc.com.br/x=/1600x800/https://agenciabrasil.ebc.com.br/sites/default/"
            + "files/thumbnails/image/2026/08/05/_int1688.jpg?itok=mTNNAzwV";
    assertThat(ArticleImages.normalize(ebc, null)).contains(ebc);
  }

  // g1: o feed e a og:image apontam para o original (7958 px, 4,6 MB); o corpo da página traz a
  // mesma foto recortada pelo serviço de imagens em vários tamanhos.
  private static final String G1_PHOTO =
      "i.s3.glbimg.com/v1/AUTH_59ed/internal_photos/bs/2026/n/S/TKeMkiRcKerUXLt8uFiQ/ap2631.jpg";
  private static final String G1_FEED = "https://s2-g1.glbimg.com/lUmS=/" + G1_PHOTO;
  private static final String G1_OG =
      "https://s2-g1.glbimg.com/3QZm=/7958x0/filters:format(jpeg)/https://" + G1_PHOTO;
  private static final String G1_PAGE =
      "<html><head><meta property='og:image' content='"
          + G1_OG
          + "'></head><body><amp-img srcset=\""
          + "https://s2-g1.glbimg.com/PZpa=/0x0:7958x5305/1000x0/smart/filters:strip_icc()/"
          + G1_PHOTO
          + " 1000w, https://s2-g1.glbimg.com/2jm9=/0x0:7958x5305/984x0/smart/filters:strip_icc()/"
          + G1_PHOTO
          + " 984w, https://s2-g1.glbimg.com/F3zi=/0x0:7958x5305/640x0/smart/filters:strip_icc()/"
          + G1_PHOTO
          + " 640w\" src=\"https://s2-g1.glbimg.com/x.jpg\">"
          // Foto de outra matéria (leia também): não pode virar a capa desta.
          + "<img srcset='https://s2-g1.glbimg.com/Q0Zx=/1080x608/i.s3.glbimg.com/v1/AUTH_59ed/"
          + "internal_photos/bs/2026/K/N/afMgAUSberKAkF2ADwXA/outra.jpeg 1080w'></body></html>";

  @Test
  void prefersTheLightVersionOfTheSamePhotoAndKeepsTheOriginalAsFallback() {
    URI page = URI.create("https://g1.globo.com/economia/noticia/fortuna.ghtml");
    var lighter = ArticleImages.lighterVersions(G1_PAGE, page);
    String light =
        "https://s2-g1.glbimg.com/2jm9=/0x0:7958x5305/984x0/smart/filters:strip_icc()/" + G1_PHOTO;

    var cover =
        ArticleImages.cover(List.of(G1_FEED), ArticleImages.fromPage(G1_PAGE, page), lighter);
    assertThat(cover.url()).isEqualTo(light);
    assertThat(cover.fallback()).isEqualTo(G1_FEED);

    // Sem foto no feed (Google News): a og:image, também trocada pela versão leve.
    var fromPage = ArticleImages.cover(List.of(), ArticleImages.fromPage(G1_PAGE, page), lighter);
    assertThat(fromPage.url()).isEqualTo(light);
    assertThat(fromPage.fallback()).isEqualTo(G1_OG);
    assertThat(lighter.values()).noneMatch(url -> url.contains("640x0")).hasSize(2);
  }

  @Test
  void matchesWordPressCopiesOfThePhotoAndIgnoresTinyOnes() {
    URI page = URI.create("https://site.com.br/noticia/");
    String html =
        "<img srcset='https://site.com.br/wp-content/uploads/2026/11/foto-300x200.jpg 300w,"
            + " https://site.com.br/wp-content/uploads/2026/11/foto-768x512.jpg 768w,"
            + " https://site.com.br/wp-content/uploads/2026/11/foto-1536x1024.jpg 1536w'>";
    var cover =
        ArticleImages.cover(
            List.of("https://site.com.br/wp-content/uploads/2026/11/foto-scaled.jpg"),
            List.of(),
            ArticleImages.lighterVersions(html, page));
    assertThat(cover.url())
        .isEqualTo("https://site.com.br/wp-content/uploads/2026/11/foto-1536x1024.jpg");

    String small =
        "<img srcset='https://site.com.br/wp-content/uploads/2026/11/foto-300x200.jpg 300w,"
            + " https://site.com.br/wp-content/uploads/2026/11/foto-768x512.jpg 768w'>";
    assertThat(ArticleImages.lighterVersions(small, page))
        .containsValue("https://site.com.br/wp-content/uploads/2026/11/foto-768x512.jpg");
  }

  @Test
  void fallbackIsTheNextDifferentPhoto() {
    var cover =
        ArticleImages.cover(
            List.of("https://cdn.example.com/feed.jpg"),
            List.of("https://cdn.example.com/feed.jpg", "https://cdn.example.com/og.jpg"),
            Map.of());
    assertThat(cover)
        .isEqualTo(
            new ArticleImages.Cover(
                "https://cdn.example.com/feed.jpg", "https://cdn.example.com/og.jpg"));
    assertThat(ArticleImages.cover(List.of("https://cdn.example.com/a.jpg"), List.of(), Map.of()))
        .isEqualTo(new ArticleImages.Cover("https://cdn.example.com/a.jpg", null));
    assertThat(ArticleImages.cover(List.of(), List.of(), Map.of()))
        .isEqualTo(ArticleImages.Cover.NONE);
  }
}
