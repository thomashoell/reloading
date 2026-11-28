package de.tho.reloading.entity;

import de.tho.reloading.utility.CaseStep;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.time.LocalDate;
import java.util.UUID;

/** A working step that was done on a {@link ProcessedCase}, and when. */
@Getter
@Setter
@NoArgsConstructor
public class ProcessedCaseStep {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID processedCase;
    private CaseStep step;
    private LocalDate doneOn;
}
