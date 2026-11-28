package de.tho.reloading.web;

import de.tho.reloading.utility.CaseStep;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** One working step in the form of a case batch: done if it has a date. */
@Getter
@Setter
@NoArgsConstructor
public class StepForm {

    private CaseStep step;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate doneOn;

    public StepForm(CaseStep step, LocalDate doneOn) {
        this.step = step;
        this.doneOn = doneOn;
    }
}
