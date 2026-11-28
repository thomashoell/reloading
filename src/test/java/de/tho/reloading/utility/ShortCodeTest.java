package de.tho.reloading.utility;

import de.tho.reloading.utility.ShortCode.Kind;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ShortCodeTest {

    @Test
    void shouldPrintTheKindInFrontOfTheValue() {
        assertThat(Kind.CASES.format("7K3QF")).isEqualTo("H-7K3QF");
        assertThat(Kind.CARTRIDGES.format("4MT9X")).isEqualTo("P-4MT9X");
        // an object that was saved and not read again has no code yet
        assertThat(Kind.CASES.format(null)).isEmpty();
    }

    @Test
    void shouldReadWhatAUserTypes() {
        assertThat(ShortCode.parse("H-7K3QF")).isEqualTo(new ShortCode(Kind.CASES, "7K3QF"));
        assertThat(ShortCode.parse(" h 7k3qf ")).isEqualTo(new ShortCode(Kind.CASES, "7K3QF"));
        assertThat(ShortCode.parse("h7k3qf")).isEqualTo(new ShortCode(Kind.CASES, "7K3QF"));
        assertThat(ShortCode.parse("p-4mt9x")).isEqualTo(new ShortCode(Kind.CARTRIDGES, "4MT9X"));
        // without the letter the kind is open
        assertThat(ShortCode.parse("7k3qf")).isEqualTo(new ShortCode(null, "7K3QF"));
        // five characters that start with H or P are a value, not a kind with four characters;
        // so a code that lost its last character reads as a value, which then is simply not found
        assertThat(ShortCode.parse("HAB23")).isEqualTo(new ShortCode(null, "HAB23"));
        assertThat(ShortCode.parse("HHAB23")).isEqualTo(new ShortCode(Kind.CASES, "HAB23"));
        assertThat(ShortCode.parse("H-7K3Q")).isEqualTo(new ShortCode(null, "H7K3Q"));
    }

    @Test
    void shouldRejectWhatIsNoCode() {
        assertThat(ShortCode.parse(null)).isNull();
        assertThat(ShortCode.parse("")).isNull();
        assertThat(ShortCode.parse("H-7K3")).isNull();
        assertThat(ShortCode.parse("H-7K3QFF")).isNull();
        assertThat(ShortCode.parse("X-7K3QF")).isNull();
        // characters that are never in a code: 0, O, 1, I
        assertThat(ShortCode.parse("H-7K3Q0")).isNull();
        assertThat(ShortCode.parse("H-7K3QO")).isNull();
        assertThat(ShortCode.parse("H-1K3QF")).isNull();
        assertThat(ShortCode.parse("H-IK3QF")).isNull();
        assertThat(ShortCode.parse("../processed-cases")).isNull();
        assertThat(ShortCode.parse("H-7K3QF' OR '1'='1")).isNull();
    }
}
