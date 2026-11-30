package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.time.Instant;
import java.util.UUID;

/**
 * What a user says about a load, a cartridge batch or a velocity series; exactly one of the three is set.
 * Comments are shown in the order they were written and are not changed afterwards.
 */
@Getter
@Setter
@NoArgsConstructor
public class Comment {
    @Id
    private UUID id;
    // the app_user who wrote it; not necessarily the owner of what it is about
    private UUID author;
    private Instant createdAt;
    private String text;
    private UUID load;
    private UUID cartridgeBatch;
    private UUID velocitySeries;
    private UUID ladder;
}
