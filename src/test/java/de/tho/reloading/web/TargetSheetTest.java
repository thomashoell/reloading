package de.tho.reloading.web;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class TargetSheetTest {

    private static List<Double> verticals(TargetSheet.Page page, String kind) {
        return page.lines().stream().filter(line -> line.kind().equals(kind) && line.x1() == line.x2())
                .map(TargetSheet.Line::x1).sorted().toList();
    }

    private static double ring(TargetSheet.Page page) {
        return page.circles().stream().filter(circle -> circle.kind().equals("ring")).findFirst().orElseThrow().r();
    }

    @Test
    void shouldDrawACellPerClickAt100Meters() {
        TargetSheet.Page mil = TargetSheet.single(TargetSheet.Raster.MIL, 100);
        List<Double> lines = verticals(mil, "grid");
        // 1/10 MIL is 10 mm at 100 m; a line goes through the point of aim
        assertThat(lines).contains(TargetSheet.CENTER_X);
        assertThat(lines.get(1) - lines.get(0)).isCloseTo(10.0, within(0.001));
        assertThat(verticals(mil, "sub")).isEmpty();
        // the big target and two small ones, and the line 4 cm high
        assertThat(mil.paths()).hasSize(3);
        assertThat(ring(mil)).isEqualTo(50);
        assertThat(mil.lines()).filteredOn(line -> line.kind().equals("gee")).singleElement()
                .satisfies(line -> assertThat(line.y1()).isEqualTo(TargetSheet.CENTER_Y - 40));
        assertThat(mil.labels()).extracting(TargetSheet.Label::text).contains("0", "+4", "-13", "8", "GEE: 4 cm hoch auf 100 m",
                // what the axes count, and the centimeters at the top
                "Klicks (1/10 MIL) · 1 Klick = 10 mm · seitlich", "Klicks (1/10 MIL) · 1 Klick = 10 mm · Höhe",
                "Zentimeter auf dem Papier:");
        assertThat(mil.labels()).filteredOn(label -> label.kind().equals("top")).extracting(TargetSheet.Label::text)
                .contains("0", "1", "8").doesNotContain("1.0");
        assertThat(TargetSheet.single(TargetSheet.Raster.MOA, 300).labels())
                .filteredOn(label -> label.kind().equals("top")).extracting(TargetSheet.Label::text)
                .contains("0", "2.2", "4.4", "6.5");
        assertThat(TargetSheet.single(TargetSheet.Raster.MOA, 300).labels()).extracting(TargetSheet.Label::text)
                .contains("Klicks (1/4 MOA) · 1 Klick = 21.82 mm · Höhe");

        // 1/4 MOA is 7.27 mm at 100 m
        List<Double> moa = verticals(TargetSheet.single(TargetSheet.Raster.MOA, 100), "grid");
        assertThat(moa.get(1) - moa.get(0)).isCloseTo(7.272, within(0.001));
        assertThat(TargetSheet.legend(TargetSheet.Raster.MOA, 100)).isEqualTo("1 Kästchen = 1 Klick (1/4 MOA) = 7.27 mm auf 100 m");
        assertThat(TargetSheet.subLegend(TargetSheet.Raster.MOA, 100)).isNull();
    }

    @Test
    void shouldGrowWithTheDistanceAndKeepTheClicksOf100MetersDashed() {
        TargetSheet.Page page = TargetSheet.single(TargetSheet.Raster.MIL, 300);
        // a click is 30 mm at 300 m, with two dashed lines 10 mm apart in between
        List<Double> clicks = verticals(page, "grid");
        assertThat(clicks.get(1) - clicks.get(0)).isCloseTo(30.0, within(0.001));
        List<Double> dashed = verticals(page, "sub");
        assertThat(dashed).hasSize((clicks.size() - 1) * 2 + (int) dashed.stream().filter(x -> x < clicks.getFirst()
                || x > clicks.getLast()).count());
        assertThat(dashed).allSatisfy(x -> assertThat((x - TargetSheet.CENTER_X) % 10).isCloseTo(0, within(0.001)));
        // only the target in the middle, no line for 100 m
        assertThat(page.paths()).hasSize(1);
        assertThat(page.lines()).noneMatch(line -> line.kind().equals("gee"));
        assertThat(TargetSheet.legend(TargetSheet.Raster.MIL, 300)).isEqualTo("1 Kästchen = 1 Klick (1/10 MIL) = 30 mm auf 300 m");
        assertThat(TargetSheet.subLegend(TargetSheet.Raster.MIL, 300)).isEqualTo("Gestrichelt: 10 mm, die Breite eines Klicks auf 100 m");
    }

    @Test
    void shouldKeepTheTargetOnTheSheetAtAnyDistance() {
        for (TargetSheet.Raster raster : TargetSheet.Raster.values()) {
            for (int distance : TargetSheet.distances()) {
                TargetSheet.Page page = TargetSheet.single(raster, distance);
                double radius = ring(page);
                assertThat(TargetSheet.CENTER_Y - radius).as(raster + " " + distance).isGreaterThan(TargetSheet.TOP);
                assertThat(TargetSheet.CENTER_Y + radius).isLessThan(TargetSheet.BOX_TOP);
                assertThat(TargetSheet.CENTER_X - radius).isGreaterThan(TargetSheet.LEFT);
                assertThat(TargetSheet.CENTER_X + radius).isLessThan(TargetSheet.RIGHT);
                assertThat(page.lines()).allSatisfy(line -> {
                    assertThat(line.x1()).isBetween(TargetSheet.LEFT - 0.01, TargetSheet.RIGHT + 0.01);
                    assertThat(line.y1()).isBetween(TargetSheet.TOP - 0.01, TargetSheet.BOTTOM + 0.01);
                });
            }
        }
        // it grows from 100 to 200 m, then it has reached what the sheet takes
        assertThat(ring(TargetSheet.single(TargetSheet.Raster.MIL, 200))).isGreaterThan(50)
                .isEqualTo(ring(TargetSheet.single(TargetSheet.Raster.MIL, 1000)));
        assertThat(TargetSheet.distance(null)).isEqualTo(100);
        assertThat(TargetSheet.distance(150)).isEqualTo(100);
        assertThat(TargetSheet.distance(700)).isEqualTo(700);
    }

    @Test
    void shouldGiveEveryStepOfALadderATargetOfItsOwn() {
        List<String> steps = IntStream.rangeClosed(1, 8).mapToObj(step -> "Stufe " + step).toList();

        // six fit a sheet at 100 m, the other two go on a second one
        List<TargetSheet.Page> pages = TargetSheet.ladder(TargetSheet.Raster.MIL, 100, steps);
        assertThat(pages).hasSize(2);
        assertThat(pages.get(0).paths()).hasSize(6);
        assertThat(pages.get(1).paths()).hasSize(2);
        assertThat(pages.get(0).labels()).extracting(TargetSheet.Label::text)
                .containsExactly("Stufe 1", "Stufe 2", "Stufe 3", "Stufe 4", "Stufe 5", "Stufe 6");
        assertThat(pages.get(1).labels()).extracting(TargetSheet.Label::text).containsExactly("Stufe 7", "Stufe 8");

        for (TargetSheet.Raster raster : TargetSheet.Raster.values()) {
            for (int distance : TargetSheet.distances()) {
                List<TargetSheet.Page> sheets = TargetSheet.ladder(raster, distance, steps);
                assertThat(sheets.stream().mapToInt(sheet -> sheet.paths().size()).sum()).isEqualTo(8);
                for (TargetSheet.Page sheet : sheets) {
                    List<TargetSheet.Circle> dots = sheet.circles();
                    // every target on the sheet, above the box, on a crossing of the grid
                    assertThat(dots).allSatisfy(dot -> {
                        assertThat(dot.cx()).as(raster + " " + distance).isBetween(TargetSheet.LEFT + 25, TargetSheet.RIGHT - 25);
                        assertThat(dot.cy()).isBetween(TargetSheet.TOP + 25, TargetSheet.BOX_TOP - 25);
                        assertThat(verticals(sheet, "grid")).anySatisfy(x -> assertThat(x).isCloseTo(dot.cx(), within(0.01)));
                    });
                    // and none in the way of another
                    for (int i = 0; i < dots.size(); i++) {
                        for (int j = i + 1; j < dots.size(); j++) {
                            assertThat(Math.max(Math.abs(dots.get(i).cx() - dots.get(j).cx()),
                                    Math.abs(dots.get(i).cy() - dots.get(j).cy()))).isGreaterThan(55);
                        }
                    }
                }
            }
        }
        assertThat(TargetSheet.ladder(TargetSheet.Raster.MIL, 100, List.of())).isEmpty();
    }
}
