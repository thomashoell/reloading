package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class UnitsTest {

    @Test
    void shouldConvertGrainsToKilograms() {
        assertThat(WeightUnit.GRAIN.toSi(new BigDecimal("140"))).isEqualByComparingTo("0.0090718474");
        assertThat(WeightUnit.GRAIN.toSi(new BigDecimal("41.5"))).isEqualByComparingTo("0.002689154765");
        assertThat(WeightUnit.GRAM.toSi(new BigDecimal("9.07"))).isEqualByComparingTo("0.00907");
    }

    @Test
    void shouldConvertLengthsToMeters() {
        assertThat(LengthUnit.MILLIMETER.toSi(new BigDecimal("6.71"))).isEqualByComparingTo("0.00671");
        assertThat(LengthUnit.INCH.toSi(new BigDecimal("0.264"))).isEqualByComparingTo("0.0067056");
    }

    @Test
    void shouldReturnTheEnteredValueForInputFields() {
        assertThat(WeightUnit.GRAIN.fromSi(new BigDecimal("0.0090718474")).toPlainString()).isEqualTo("140");
        assertThat(WeightUnit.GRAIN.fromSi(new BigDecimal("0.002689154765")).toPlainString()).isEqualTo("41.5");
        assertThat(LengthUnit.INCH.fromSi(new BigDecimal("0.0067056")).toPlainString()).isEqualTo("0.264");
        assertThat(LengthUnit.MILLIMETER.fromSi(new BigDecimal("0.1")).toPlainString()).isEqualTo("100");
    }

    @Test
    void shouldKeepTheStoredValueWhenEditedInAnotherUnit() {
        BigDecimal stored = new BigDecimal("0.00671"); // entered as 6.71 mm

        BigDecimal inInches = LengthUnit.INCH.fromSi(stored);

        assertThat(LengthUnit.INCH.toSi(inInches)).isEqualByComparingTo(stored);
    }

    @Test
    void shouldFormatRoundedForDisplay() {
        assertThat(WeightUnit.GRAIN.format(new BigDecimal("0.0090718474"))).isEqualTo("140");
        assertThat(WeightUnit.GRAM.format(new BigDecimal("0.0090718474"))).isEqualTo("9.072");
        assertThat(LengthUnit.MILLIMETER.format(new BigDecimal("0.00671"))).isEqualTo("6.71");
        assertThat(LengthUnit.INCH.format(new BigDecimal("0.00671"))).isEqualTo("0.2642");
        assertThat(LengthUnit.INCH.format(null)).isEmpty();
    }

    @Test
    void shouldPassNullThrough() {
        assertThat(WeightUnit.GRAIN.toSi(null)).isNull();
        assertThat(LengthUnit.INCH.fromSi(null)).isNull();
    }

    @Test
    void shouldFormatWithFixedDecimalPlaces() {
        assertThat(LengthUnit.INCH.format(new BigDecimal("0.00762"), 3)).isEqualTo("0.300");
        assertThat(LengthUnit.MILLIMETER.format(new BigDecimal("0.0066"), 2)).isEqualTo("6.60");
        assertThat(LengthUnit.MILLIMETER.format(null, 2)).isEmpty();
    }

    @Test
    void shouldFormatBulletDiameterInInchesAndMillimeters() {
        assertThat(LengthUnit.formatDiameter(new BigDecimal("0.0067056"))).isEqualTo(".264 in (6.71 mm)");
        assertThat(LengthUnit.formatDiameter(new BigDecimal("0.00782320"))).isEqualTo(".308 in (7.82 mm)");
        assertThat(LengthUnit.formatDiameter(new BigDecimal("0.0095250"))).isEqualTo(".375 in (9.53 mm)");
        assertThat(LengthUnit.formatDiameter(new BigDecimal("0.0043688"))).isEqualTo(".172 in (4.37 mm)");
        // one inch and more keeps its integer part
        assertThat(LengthUnit.formatDiameter(new BigDecimal("0.0254"))).isEqualTo("1.000 in (25.40 mm)");
        assertThat(LengthUnit.formatDiameter(null)).isEmpty();
    }

    @Test
    void shouldFormatLengthInMillimetersAndInches() {
        assertThat(LengthUnit.formatMillimetersAndInches(new BigDecimal("0.66"))).isEqualTo("660 mm (25.98 in)");
        assertThat(LengthUnit.formatInchesAndMillimeters(new BigDecimal("0.0073406"), 3)).isEqualTo(".289 in (7.341 mm)");
        assertThat(LengthUnit.formatInchesAndMillimeters(new BigDecimal("0.00762"), 3)).isEqualTo(".300 in (7.62 mm)");
        assertThat(LengthUnit.formatMillimetersAndInches(new BigDecimal("0.2032"))).isEqualTo("203.2 mm (8 in)");
        assertThat(LengthUnit.formatMillimetersAndInches(new BigDecimal("0.6604"))).isEqualTo("660.4 mm (26 in)");
        assertThat(LengthUnit.formatMillimetersAndInches(null)).isEmpty();
    }

    @Test
    void shouldNameBulletWeightsInGrainsWithGramsInBrackets() {
        // 140 gr and 168 gr
        assertThat(WeightUnit.GRAIN.formatBullet(new BigDecimal("0.0090718474"))).isEqualTo("140 gr (9.1 g)");
        assertThat(WeightUnit.GRAIN.formatBullet(new BigDecimal("0.01088621688"))).isEqualTo("168 gr (10.9 g)");
        assertThat(WeightUnit.GRAM.formatBullet(new BigDecimal("0.0090718474"))).isEqualTo("9.072 g");
        assertThat(WeightUnit.GRAIN.formatBullet(null)).isEmpty();
        assertThat(WeightUnit.grams(new BigDecimal("0.009"))).isEqualTo("9.0 g");
    }
}
