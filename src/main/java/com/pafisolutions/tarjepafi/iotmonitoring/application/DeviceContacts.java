package com.pafisolutions.tarjepafi.iotmonitoring.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * When each device last sent a heartbeat or telemetry, in real time, since the application started. It tells the
 * readers with a device behind them (the Wokwi one) from the seeded ones, which nothing speaks for. Kept in
 * memory: after a restart a live device is known again with its next heartbeat.
 */
@Component
public class DeviceContacts {

  private final Clock realClock;
  private final Map<String, Instant> lastContact = new ConcurrentHashMap<>();

  @Autowired
  public DeviceContacts() {
    this(Clock.systemUTC());
  }

  DeviceContacts(Clock realClock) {
    this.realClock = realClock;
  }

  public void record(String readerId) {
    lastContact.put(readerId, realClock.instant());
  }

  /** True when a device has spoken for this reader and then stayed silent longer than {@code tolerance}. */
  public boolean hasGoneSilent(String readerId, Duration tolerance) {
    Instant last = lastContact.get(readerId);
    return last != null && Duration.between(last, realClock.instant()).compareTo(tolerance) > 0;
  }
}
