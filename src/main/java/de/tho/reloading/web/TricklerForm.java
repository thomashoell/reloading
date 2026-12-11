package de.tho.reloading.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class TricklerForm {

    @NotBlank(message = "Bitte eine Bezeichnung angeben.")
    @Size(max = 100, message = "Höchstens 100 Zeichen.")
    private String name;

    @NotBlank(message = "Bitte die Adresse des Tricklers angeben.")
    @Size(max = 200, message = "Höchstens 200 Zeichen.")
    private String address;

    // a profile of the device; empty: whichever is active there
    private String profile;
}
