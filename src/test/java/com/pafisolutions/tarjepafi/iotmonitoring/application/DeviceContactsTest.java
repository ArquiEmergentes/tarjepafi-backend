package com.pafisolutions.tarjepafi.iotmonitoring.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class DeviceContactsTest {

  private static final Duration TOLERANCE = Duration.ofSeconds(180);

  private Instant now = Instant.parse("2026-10-07T14:00:00Z");

  private final Clock clock =
      new Clock() {
        @Override
        public ZoneId getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
          return this;
        }

        @Override
        public Instant instant() {
          return now;
        }
      };

  private final DeviceContacts contacts = new DeviceContacts(clock);

  @Test
  void hasGoneSilent_readerWithoutADevice_isFalse() {
    now = now.plus(Duration.ofHours(1));

    assertThat(contacts.hasGoneSilent("RDR-A-302", TOLERANCE)).isFalse();
  }

  @Test
  void hasGoneSilent_deviceHeardWithinTheTolerance_isFalse() {
    contacts.record("RDR-A-301");
    now = now.plus(TOLERANCE);

    assertThat(contacts.hasGoneSilent("RDR-A-301", TOLERANCE)).isFalse();
  }

  @Test
  void hasGoneSilent_deviceSilentLongerThanTheTolerance_isTrue() {
    contacts.record("RDR-A-301");
    now = now.plus(TOLERANCE).plusSeconds(1);

    assertThat(contacts.hasGoneSilent("RDR-A-301", TOLERANCE)).isTrue();
  }
}
