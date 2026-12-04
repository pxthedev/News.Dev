package br.com.radar.waitlist;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** Texto do email de boas-vindas da lista de espera (texto puro + HTML). */
@Component
public class WaitlistEmail {
  public record Message(String subject, String text, String html) {}

  private final String appUrl;

  public WaitlistEmail(@Value("${radar.waitlist.app-url:}") String appUrl) {
    this.appUrl = appUrl.strip();
  }

  public Message welcome(long position, int limit) {
    String number = String.format("%,d", position).replace(',', '.');
    String subject = "Sua vaga de fundador no NewsHertz: nº " + number;
    String download = appUrl.isBlank() ? "" : "\n\nBaixe o app: " + appUrl;
    String text =
        "Você garantiu a vaga nº "
            + number
            + " de "
            + limit
            + " na lista de espera da Comunidade NewsHertz.\n\n"
            + "Pra receber o selo de fundador, crie sua conta no app usando este mesmo email. "
            + "Se você já tem conta com ele, o selo aparece no seu perfil na próxima vez que entrar."
            + download
            + "\n\nAvisamos por aqui quando a Comunidade abrir.\n\n"
            + "NewsHertz · Tecnologia, antes de todo mundo.";

    String button =
        appUrl.isBlank()
            ? ""
            : "<p style=\"margin:28px 0 0\"><a href=\""
                + HtmlUtils.htmlEscape(appUrl)
                + "\" style=\"display:inline-block;background:#D4FF3A;color:#0D1400;"
                + "font-weight:600;text-decoration:none;padding:14px 26px;border-radius:999px\">"
                + "Baixar o app e criar conta</a></p>";
    String html =
        "<!doctype html><html lang=\"pt-BR\"><body style=\"margin:0;background:#F5F5F7;"
            + "font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;"
            + "color:#0B0B0C\">"
            + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
            + "style=\"padding:32px 16px\"><tr><td align=\"center\">"
            + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
            + "style=\"max-width:520px;background:#FFFFFF;border-radius:24px;overflow:hidden\">"
            + "<tr><td style=\"background:#D4FF3A;padding:28px 32px;color:#0D1400\">"
            + "<p style=\"margin:0;font-family:Menlo,Consolas,monospace;font-weight:700;"
            + "font-size:18px\">NewsHertz</p>"
            + "<p style=\"margin:20px 0 0;font-size:14px;font-weight:600\">Selo de fundador</p>"
            + "<p style=\"margin:4px 0 0;font-size:56px;line-height:1;font-weight:800;"
            + "letter-spacing:-2px\">nº "
            + number
            + "</p>"
            + "<p style=\"margin:8px 0 0;font-size:14px\">de "
            + limit
            + " vagas</p></td></tr>"
            + "<tr><td style=\"padding:28px 32px 32px;font-size:16px;line-height:1.55\">"
            + "<p style=\"margin:0;font-size:22px;font-weight:700;letter-spacing:-.5px\">"
            + "Sua vaga está garantida.</p>"
            + "<p style=\"margin:12px 0 0;color:#3A3A3C\">Pra receber o selo de fundador, "
            + "<b>crie sua conta no app usando este mesmo email</b>. Se você já tem conta com ele, "
            + "o selo aparece no seu perfil na próxima vez que entrar.</p>"
            + button
            + "<p style=\"margin:28px 0 0;color:#6E6E73;font-size:14px\">Avisamos por aqui quando "
            + "a Comunidade abrir.</p></td></tr></table>"
            + "<p style=\"margin:20px 0 0;color:#8E8E93;font-size:12px\">"
            + "NewsHertz · Tecnologia, antes de todo mundo.</p>"
            + "</td></tr></table></body></html>";
    return new Message(subject, text, html);
  }
}
