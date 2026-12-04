package br.com.radar.waitlist;

import br.com.radar.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Rotas públicas usadas pela landing page. */
@RestController
@RequestMapping("/v1/waitlist")
public class WaitlistController {
  /** {@code website} é um campo-isca: fica escondido na página e só robôs preenchem. */
  public record JoinRequest(
      @NotBlank @Email @Size(max = 254) String email, @Size(max = 200) String website) {}

  private final WaitlistService service;

  public WaitlistController(WaitlistService service) {
    this.service = service;
  }

  @GetMapping
  WaitlistService.Status status() {
    return service.status();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  WaitlistService.Joined join(@Valid @RequestBody JoinRequest r) {
    if (r.website() != null && !r.website().isBlank())
      throw ApiException.invalid("Não foi possível concluir a inscrição.");
    return service.join(r.email());
  }
}
