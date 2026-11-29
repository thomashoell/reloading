package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

/**
 * A case product; purchased lots are {@link CasingLot}s.
 */
@Getter
@Setter
@NoArgsConstructor
public class Casing {

    @Id
    private UUID id;

    private UUID manufacturer;
    private UUID caliber;
    // as the manufacturer calls it, e.g. "Match"; optional
    private String model;

    /**
     * What to call the casing, e.g. "Lapua Match 6.5 Creedmoor". Where the caliber is clear already, pass null
     * for it: "Lapua Match". The model is left out if there is none.
     */
    public String describe(String manufacturerName, String caliberName) {
        StringBuilder text = new StringBuilder(manufacturerName == null ? "" : manufacturerName);
        for (String part : new String[]{model, caliberName}) {
            if (part != null) {
                text.append(text.isEmpty() ? "" : " ").append(part);
            }
        }
        return text.toString();
    }
}
