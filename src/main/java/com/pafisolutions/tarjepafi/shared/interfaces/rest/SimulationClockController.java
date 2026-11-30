package com.pafisolutions.tarjepafi.shared.interfaces.rest;

import io.swagger.v3.oas.annotations.media.Schema;
import com.pafisolutions.tarjepafi.shared.application.CampusClock;
import com.pafisolutions.tarjepafi.shared.application.CampusClockMoving;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Lets the web app's NFC simulator read and move the campus clock during demos. Moving it is only
 * possible when {@code tarjepafi.clock.mode=simulated}.
 */
@RestController
@RequestMapping("/api/v1/simulation/clock")
public class SimulationClockController {

  public record ClockResource(@Schema(example = "2026-10-07T09:50:00") LocalDateTime now, @Schema(example = "true") boolean simulated) {}

  public record MoveClockResource(@Schema(example = "2026-10-07T10:00:00") @NotNull LocalDateTime now) {}

  private final CampusClock clock;
  private final ApplicationEventPublisher events;

  public SimulationClockController(CampusClock clock, ApplicationEventPublisher events) {
    this.clock = clock;
    this.events = events;
  }

  @GetMapping
  public ClockResource current() {
    return new ClockResource(clock.now(), clock.isSimulated());
  }

  @PutMapping
  public ClockResource move(@Valid @RequestBody MoveClockResource body) {
    if (!clock.isSimulated()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "The campus clock follows real time");
    }
    events.publishEvent(new CampusClockMoving(clock.now(), body.now()));
    clock.moveTo(body.now());
    return current();
  }
}
