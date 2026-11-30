package de.tho.reloading.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The figures the application shows are calculated by the database, here and nowhere else: mean, median,
 * standard deviation, extreme spread and the trend of velocity over temperature. Java only converts units and
 * draws. None of them is stored: they are calculated from the shots and measurements whenever they are asked for.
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

    /**
     * What the measured bullets of one or more bullet lots say together: the median of their weights in
     * kilograms and of their lengths in meters.
     *
     * @param weights number of weighed bullets; weight is null if it is 0
     * @param lengths number of measured bullets; length is null if it is 0
     * @param lots    number of lots those bullets belong to
     */
    public record BulletFigures(int weights, BigDecimal weight, int lengths, BigDecimal length, int lots) {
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

    /**
     * The figures of these velocity series of this owner, each from its own shots, in meters per second.
     *
     * @return series id to its figures; a series without shots is left out
     */
    public Map<UUID, VelocityFigures> ofSeries(UUID owner, Collection<UUID> series) {
        Map<UUID, VelocityFigures> figures = new HashMap<>();
        if (series.isEmpty()) {
            return figures;
        }
        jdbc.sql("""
                        SELECT velocity_series AS id, count(*) AS shots, round(avg(velocity), 2) AS mean,
                               round(stddev_pop(velocity), 2) AS sd, max(velocity) - min(velocity) AS es
                          FROM shot
                         WHERE owner = :owner AND velocity_series IN (:series)
                         GROUP BY velocity_series
                        """)
                .param("owner", owner)
                .param("series", series)
                .query((row, number) -> {
                    figures.put(row.getObject("id", UUID.class), new VelocityFigures(row.getInt("shots"),
                            row.getBigDecimal("mean"), row.getBigDecimal("sd"), row.getBigDecimal("es")));
                    return number;
                })
                .list();
        return figures;
    }

    /**
     * The figures of all shots of all velocity series of each of these cartridge batches of this owner, in meters
     * per second: what the cartridges of a batch did, however many series they were shot in.
     *
     * @return batch id to its figures; a batch without shots is left out
     */
    public Map<UUID, VelocityFigures> ofBatches(UUID owner, Collection<UUID> batches) {
        Map<UUID, VelocityFigures> figures = new HashMap<>();
        if (batches.isEmpty()) {
            return figures;
        }
        jdbc.sql("""
                        SELECT velocity_series.cartridge_batch AS id, count(*) AS shots,
                               round(avg(shot.velocity), 2) AS mean, round(stddev_pop(shot.velocity), 2) AS sd,
                               max(shot.velocity) - min(shot.velocity) AS es
                          FROM shot JOIN velocity_series ON velocity_series.id = shot.velocity_series
                         WHERE shot.owner = :owner AND velocity_series.cartridge_batch IN (:batches)
                         GROUP BY velocity_series.cartridge_batch
                        """)
                .param("owner", owner)
                .param("batches", batches)
                .query((row, number) -> {
                    figures.put(row.getObject("id", UUID.class), new VelocityFigures(row.getInt("shots"),
                            row.getBigDecimal("mean"), row.getBigDecimal("sd"), row.getBigDecimal("es")));
                    return number;
                })
                .list();
        return figures;
    }

    /** The figures of one velocity series of this owner; null if it has no shots. */
    public VelocityFigures ofSeries(UUID owner, UUID series) {
        return ofSeries(owner, List.of(series)).get(series);
    }

    /**
     * The case capacity of these case batches of this owner in kilograms of water: the median of the measurements
     * of each batch.
     *
     * @return batch id to its case capacity; a batch without measurements is left out
     */
    public Map<UUID, BigDecimal> caseCapacities(UUID owner, Collection<UUID> batches) {
        Map<UUID, BigDecimal> capacities = new HashMap<>();
        if (batches.isEmpty()) {
            return capacities;
        }
        jdbc.sql("""
                        SELECT processed_case AS id,
                               CAST(percentile_cont(0.5) WITHIN GROUP (ORDER BY water_capacity) AS numeric) AS median
                          FROM case_capacity_measurement
                         WHERE owner = :owner AND processed_case IN (:batches)
                         GROUP BY processed_case
                        """)
                .param("owner", owner)
                .param("batches", batches)
                .query((row, number) -> {
                    capacities.put(row.getObject("id", UUID.class), row.getBigDecimal("median"));
                    return number;
                })
                .list();
        return capacities;
    }

    /** The case capacity of one case batch of this owner in kilograms of water; null without measurements. */
    public BigDecimal caseCapacity(UUID owner, UUID batch) {
        return caseCapacities(owner, List.of(batch)).get(batch);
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
                        SELECT regr_slope(figures.mean, velocity_series.temperature) AS slope,
                               avg(velocity_series.temperature) - 273.15 AS temperature,
                               avg(figures.mean) AS velocity
                          FROM velocity_series
                          JOIN (SELECT velocity_series AS id, round(avg(velocity), 2) AS mean
                                  FROM shot
                                 WHERE owner = :owner
                                 GROUP BY velocity_series) AS figures ON figures.id = velocity_series.id
                         WHERE velocity_series.owner = :owner AND velocity_series.load = :load
                           AND velocity_series.temperature IS NOT NULL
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

    /** The measured bullets of one bullet lot of this owner. */
    public BulletFigures ofBulletLot(UUID owner, UUID lot) {
        return jdbc.sql(BULLET_FIGURES + " WHERE owner = :owner AND bullet_lot = :lot")
                .param("owner", owner)
                .param("lot", lot)
                .query(StatisticsRepository::bulletFigures)
                .single();
    }

    /**
     * The measured bullets a load of this owner is made of: those of all bullet lots its cartridge batches were
     * loaded from, taken together. A load without a cartridge batch has no lots yet; then it is all lots the
     * owner has of the bullet of the load.
     *
     * @param bullet the bullet of the load
     */
    public BulletFigures bulletsOfLoad(UUID owner, UUID load, UUID bullet) {
        return jdbc.sql(BULLET_FIGURES + """
                         WHERE owner = :owner
                           AND bullet_lot IN (SELECT bullet_lot FROM cartridge_batch WHERE owner = :owner AND load = :load
                                              UNION ALL
                                              SELECT id FROM bullet_lot
                                               WHERE owner = :owner AND bullet = :bullet
                                                 AND NOT EXISTS (SELECT 1 FROM cartridge_batch
                                                                  WHERE owner = :owner AND load = :load))
                        """)
                .param("owner", owner)
                .param("load", load)
                .param("bullet", bullet)
                .query(StatisticsRepository::bulletFigures)
                .single();
    }

    private static final String BULLET_FIGURES = """
            SELECT count(weight) AS weights,
                   CAST(percentile_cont(0.5) WITHIN GROUP (ORDER BY weight) AS numeric) AS weight,
                   count(length) AS lengths,
                   CAST(percentile_cont(0.5) WITHIN GROUP (ORDER BY length) AS numeric) AS length,
                   count(DISTINCT bullet_lot) AS lots
              FROM bullet_measurement
            """;

    private static BulletFigures bulletFigures(java.sql.ResultSet row, int number) throws java.sql.SQLException {
        return new BulletFigures(row.getInt("weights"), row.getBigDecimal("weight"), row.getInt("lengths"),
                row.getBigDecimal("length"), row.getInt("lots"));
    }

    /** The values as the text of a PostgreSQL array, e.g. {864.8,863.6}; the statement casts it to numeric[]. */
    private static String array(List<BigDecimal> values) {
        return values.stream().map(BigDecimal::toPlainString).collect(Collectors.joining(",", "{", "}"));
    }
}
