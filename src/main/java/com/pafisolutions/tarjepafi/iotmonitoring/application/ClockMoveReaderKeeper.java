package com.pafisolutions.tarjepafi.iotmonitoring.application;

import com.pafisolutions.tarjepafi.iotmonitoring.domain.model.Reader;
import com.pafisolutions.tarjepafi.iotmonitoring.infrastructure.persistence.ReaderRepository;
import com.pafisolutions.tarjepafi.shared.application.CampusClockMoving;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A jump of the simulated clock is not silence. The readers that were connected before the jump count as seen at
 * the new time, except those whose device has stopped sending heartbeats in real time: the connectivity monitor
 * takes them offline, so a lost connection can still be shown (TS11).
 */
@Component
public class ClockMoveReaderKeeper {

  private final ReaderRepository readers;
  private final DeviceContacts contacts;

  public ClockMoveReaderKeeper(ReaderRepository readers, DeviceContacts contacts) {
    this.readers = readers;
    this.contacts = contacts;
  }

  @EventListener
  @Transactional
  public void on(CampusClockMoving move) {
    for (Reader reader : readers.findAll()) {
      if (reader.canProcessTaps()
          && !reader.hasLostConnection(move.from())
          && !contacts.hasGoneSilent(reader.getId(), reader.silenceTolerance())) {
        reader.seenAt(move.to());
      }
    }
  }
}
