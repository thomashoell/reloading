package de.tho.reloading.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The figures the application shows are calculated by the database, here and in the "recalculate" statements of
 * {@link VelocitySeriesRepository} and {@link ProcessedCaseRepository}: mean, median, standard deviation, extreme
 * spread and the trend of velocity over temperature. Java only converts units and draws.
 * <p>
 * The standard deviation is the one of the population (divided by n, not by n - 1). That is what a Garmin Xero
 * shows, so the numbers here match the ones on the device.
 * <p>
 * Figures of stored rows are always asked for with the owner. Figures of values that are not stored yet, e.g.
 * what a user typed into a form, are calculated from the values alone.
 */
@Repository
public class StatisticsRepository {

    /**
     * What a string of shots says, in the unit of the velocities, rounded to two decimal places.
     *
     * @param count number of shots; the other figures are null if it is 0
     */
    public record VelocityFigures(int count, BigDecimal mean, BigDecimal standardDeviation, BigDecimal extremeSpread) {
    }

    /**
     * What all single shots of all velocity series of one load say together, in meters per second, rounded to
     * two decimal places.
     *
     * @param shots  number of shots; median and standard deviation are null if it is 0
     * @param series number of velocity series those shots belong to
     */
    public record LoadFigures(int shots, int series, BigDecimal median, BigDecimal standardDeviation) {
    }

    /**
     * The straight line (least squares) through mean velocity over ambient temperature of the series of one load.
     *
     * @param slope           meters per second per kelvin, which is the same per degree Celsius
     * @param meanTemperature of those series, in degrees Celsius
     * @param meanVelocity    of those series, in meters per second; the line passes through both means
     */
    public record Trend(double slope, double meanTemperature, double meanVelocity) {
    }

    private final JdbcClient jdbc;

    public StatisticsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The figures of these velocities, which need not be stored anywhere. */
    public VelocityFigures velocities(List<BigDecimal> velocities) {
        return jdbc.sql("""
                        SELECT count(*) AS shots, round(avg(v), 2) AS mean, round(stddev_pop(v), 2) AS sd,
                               max(v) - min(v) AS es
                          FROM unnest(CAST(:values AS numeric[])) AS v
                        """)
                .param("values", array(velocities))
                .query((row, number) -> new VelocityFigures(row.getInt("shots"), row.getBigDecimal("mean"),
                        row.getBigDecimal("sd"), row.getBigDecimal("es")))
                .single();
    }

    /**
     * The median of these values, which need not be stored anywhere: half of them are below it, half above, so one
     * outlier does not move it. For an even number of values it is the mean of the two in the middle.
     *
     * @return null for no values
     */
    public BigDecimal median(List<BigDecimal> values) {
        return jdbc.sql("""
                        SELECT CAST(percentile_cont(0.5) WITHIN GROUP (ORDER BY v) AS numeric) AS median
                          FROM unnest(CAST(:values AS numeric[])) AS v
                        """)
                .param("values", array(values))
                .query((row, number) -> row.getBigDecimal("median"))
                .optional()
                .orElse(null);
    }

    /** Median and standard deviation of all single shots of all velocity series of one load of this owner. */
    public LoadFigures ofLoad(UUID owner, UUID load) {
        return jdbc.sql("""
                        SELECT count(*) AS shots, count(DISTINCT shot.velocity_series) AS series,
                               round(CAST(percentile_cont(0.5) WITHIN GROUP (ORDER BY shot.velocity) AS numeric), 2) AS median,
                               round(stddev_pop(shot.velocity), 2) AS sd
                          FROM shot
                          JOIN velocity_series ON velocity_series.id = shot.velocity_series
                         WHERE shot.owner = :owner AND velocity_series.owner = :owner AND velocity_series.load = :load
                        """)
                .param("owner", owner)
                .param("load", load)
                .query((row, number) -> new LoadFigures(row.getInt("shots"), row.getInt("series"),
                        row.getBigDecimal("median"), row.getBigDecimal("sd")))
                .single();
    }

    /**
     * The trend of mean velocity over ambient temperature for the series of one load of this owner that have both.
     *
     * @return null if there is no line: fewer than two such series, or all at the same temperature
     */
    public Trend trend(UUID owner, UUID load) {
        return jdbc.sql("""
                        SELECT regr_slope(velocity_mean, temperature) AS slope,
                               avg(temperature) - 273.15 AS temperature, avg(velocity_mean) AS velocity
                          FROM velocity_series
                         WHERE owner = :owner AND load = :load
                           AND temperature IS NOT NULL AND velocity_mean IS NOT NULL
                        """)
                .param("owner", owner)
                .param("load", load)
                .query((row, number) -> {
                    double slope = row.getDouble("slope");
                    return row.wasNull() ? null : new Trend(slope, row.getDouble("temperature"), row.getDouble("velocity"));
                })
                .optional()
                .orElse(null);
    }

    /** The values as the text of a PostgreSQL array, e.g. {864.8,863.6}; the statement casts it to numeric[]. */
    private static String array(List<BigDecimal> values) {
        return values.stream().map(BigDecimal::toPlainString).collect(Collectors.joining(",", "{", "}"));
    }
}
