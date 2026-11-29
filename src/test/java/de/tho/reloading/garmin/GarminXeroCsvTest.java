package de.tho.reloading.garmin;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GarminXeroCsvTest {

    private static List<String> velocities(String content) throws GarminXeroFormatException {
        return GarminXeroCsv.velocities(content).stream().map(BigDecimal::toPlainString).toList();
    }

    @Test
    void shouldReadOnlyTheVelocitiesOfTheShots() throws Exception {
        // German export in m/s: decimal comma, byte order mark, summary below the shots
        String csv = """
                Gewehrkugel 165,0 gr
                ﻿#,Tempo (MPS),Δ Durchschnitt (MPS),KE (J),Leistungsfaktor (N⋅s),Zeit,Ölschuss,Erstschuss,Schussnotizen
                1,"864,8","1,3","3.998,4","9,2",16:45:08,,,
                2,"863,6","0,1","3.986,9","9,2",16:45:43,,,
                3,"871,0","7,5","4.055,3","9,3",16:58:01,,,
                -,,,,,,
                Ø GESCHWINDIG​KEIT,"863,5",,,,,
                STANDARDABWEICHUNG,"3,1",,,,,
                Gewicht des Projektils (GRAN),"165,0",,,,,
                Datum,"OKTOBER 23, 2026 16:42",,,,,
                """;

        assertThat(velocities(csv)).containsExactly("864.8", "863.6", "871");
    }

    @Test
    void shouldConvertFeetPerSecondAndReadBothNumberFormats() throws Exception {
        assertThat(velocities("Rifle\n#,Speed (FPS),Δ AVG (FPS)\n1,\"2,836.5\",1.0\n2,2840.1,2\n-,,\n"))
                .containsExactly("864.5652", "865.6625");
        assertThat(velocities("x\n#,Tempo (FPS)\n1,\"2.836,5\"\n")).containsExactly("864.5652");
    }

    @Test
    void shouldReadWindowsLineEndings() throws Exception {
        assertThat(velocities("x\r\n#,Tempo (MPS)\r\n1,\"864,8\"\r\n2,\"863,6\"\r\n-,,\r\n"))
                .containsExactly("864.8", "863.6");
    }

    @Test
    void shouldRejectWhatIsNoShotList() {
        assertThatThrownBy(() -> velocities(null)).isInstanceOf(GarminXeroFormatException.class);
        assertThatThrownBy(() -> velocities("")).hasMessageContaining("Kopfzeile");
        assertThatThrownBy(() -> velocities("a,b\n1,2\n")).hasMessageContaining("Kopfzeile");
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n-,,\n")).hasMessageContaining("keine Schüsse");
        assertThatThrownBy(() -> velocities("#,Tempo (KMH)\n1,\"864,8\"\n")).hasMessageContaining("Einheit");
    }

    @Test
    void shouldRejectShotsThatMakeNoSense() {
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n1,abc\n")).hasMessageContaining("Schuss 1");
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n1,=1+1\n")).hasMessageContaining("Schuss 1");
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n1,\"864,8\"\n2,\n")).hasMessageContaining("Schuss 2");
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n1,\"0,0\"\n")).hasMessageContaining("unmögliche");
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n1,\"9000,0\"\n")).hasMessageContaining("unmögliche");
        // what is quoted back stays short
        assertThatThrownBy(() -> velocities("#,Tempo (MPS)\n1," + "x".repeat(500) + "\n"))
                .satisfies(e -> assertThat(e.getMessage().length()).isLessThan(100));
    }

    @Test
    void shouldRejectTooManyShots() {
        StringBuilder csv = new StringBuilder("#,Tempo (MPS)\n");
        for (int shot = 1; shot <= GarminXeroCsv.MAX_SHOTS + 1; shot++) {
            csv.append(shot).append(",\"800,0\"\n");
        }

        assertThatThrownBy(() -> velocities(csv.toString())).hasMessageContaining("mehr als 500");
    }
}
