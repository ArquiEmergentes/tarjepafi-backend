package com.pafisolutions.tarjepafi.shared.application;

import java.time.LocalDateTime;

/**
 * Published inside the application just before an administrator moves the simulated campus clock, so a context
 * can bring its time-dependent state along. Listeners run before the clock changes.
 */
public record CampusClockMoving(LocalDateTime from, LocalDateTime to) {}
