package de.tho.reloading.repository;

import de.tho.reloading.utility.CaliberCategory;
import de.tho.reloading.utility.RimType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The figures of the calibers, for the pages that show them. Every page asks for the columns it shows and for the
 * rows it shows, nothing else: the list gets one page of {@link Summary}, the page of one caliber its
 * {@link Details}. Select boxes and names in other lists only need id and name, that is the entity
 * {@link de.tho.reloading.entity.Caliber} of the {@link CaliberRepository}.
 * <p>
 * Calibers are master data: read-only here, the rows come with changesets. All values are in SI units.
 */
@Repository
public class CaliberCatalog {

    /**
     * Row of the list.
     *
     * @param bulletDiameter in meters
     * @param caseLength     in meters
     * @param maxPressure    in pascal
     */
    public record Summary(UUID id, String name, CaliberCategory category, BigDecimal bulletDiameter,
                          BigDecimal caseLength, BigDecimal maxPressure) {
    }

    /**
     * Everything about one caliber; all but id and name may be missing. Lengths in meters, pressures in pascal.
     *
     * @param aliases                other names of the caliber
     * @param maxPressure            the maximum pressure to go by: the one of the C.I.P. if there is one
     * @param waterCapacity          in kilograms of water
     * @param waterCapacityEstimated the capacity is an estimate without a source
     * @param introduced             year
     */
    public record Details(UUID id, String name, List<String> aliases, CaliberCategory category, RimType rimType,
                          BigDecimal bulletDiameter, BigDecimal caseLength, BigDecimal rimDiameter,
                          BigDecimal baseDiameter, BigDecimal shoulderDiameter, BigDecimal neckDiameter,
                          BigDecimal maxPressure, BigDecimal maxPressureCip, BigDecimal maxPressureSaami,
                          BigDecimal waterCapacity, boolean waterCapacityEstimated, String primerType,
                          Integer introduced) {
    }

    // the name has a collation that ignores case, which can't be searched for parts; so both sides are compared
    // in lower case with the plain collation "C". strpos instead of LIKE: nothing in the search text is a wildcard
    private static final String FILTER = """
             WHERE (:q = '' OR strpos(lower(name COLLATE "C"), :q) > 0
                    OR EXISTS (SELECT 1 FROM unnest(aliases) AS alias WHERE strpos(lower(alias COLLATE "C"), :q) > 0))
               AND (:category = '' OR category = :category)
            """;

    private final JdbcClient jdbc;

    public CaliberCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param search   part of the name or of another name of the caliber, case does not matter; null or blank
     *                 for all
     * @param category null for all
     */
    public long count(String search, CaliberCategory category) {
        return jdbc.sql("SELECT count(*) FROM caliber" + FILTER)
                .param("q", normalize(search))
                .param("category", name(category))
                .query(Long.class)
                .single();
    }

    /** One page of the list, sorted by name; the filters are the ones of {@link #count}. */
    public List<Summary> page(String search, CaliberCategory category, int limit, long offset) {
        return jdbc.sql("SELECT id, name, category, bullet_diameter, case_length, max_pressure FROM caliber"
                        + FILTER + " ORDER BY name, id LIMIT :limit OFFSET :offset")
                .param("q", normalize(search))
                .param("category", name(category))
                .param("limit", limit)
                .param("offset", offset)
                .query((row, number) -> new Summary(row.getObject("id", UUID.class), row.getString("name"),
                        category(row), row.getBigDecimal("bullet_diameter"), row.getBigDecimal("case_length"),
                        row.getBigDecimal("max_pressure")))
                .list();
    }

    /** The bullet diameter of every caliber that has one, in meters. */
    public Map<UUID, BigDecimal> bulletDiameters() {
        Map<UUID, BigDecimal> diameters = new HashMap<>();
        jdbc.sql("SELECT id, bullet_diameter FROM caliber WHERE bullet_diameter IS NOT NULL")
                .query((row, number) -> diameters.put(row.getObject("id", UUID.class), row.getBigDecimal("bullet_diameter")))
                .list();
        return diameters;
    }

    public Optional<Details> find(UUID id) {
        return jdbc.sql("""
                        SELECT id, name, aliases, category, rim_type, bullet_diameter, case_length, rim_diameter,
                               base_diameter, shoulder_diameter, neck_diameter, max_pressure, max_pressure_cip,
                               max_pressure_saami, water_capacity, water_capacity_estimated, primer_type, introduced
                          FROM caliber
                         WHERE id = :id
                        """)
                .param("id", id)
                .query((row, number) -> {
                    String rimType = row.getString("rim_type");
                    int introduced = row.getInt("introduced");
                    Integer year = row.wasNull() ? null : introduced;
                    return new Details(row.getObject("id", UUID.class), row.getString("name"),
                            List.of((String[]) row.getArray("aliases").getArray()), category(row),
                            rimType == null ? null : RimType.valueOf(rimType),
                            row.getBigDecimal("bullet_diameter"), row.getBigDecimal("case_length"),
                            row.getBigDecimal("rim_diameter"), row.getBigDecimal("base_diameter"),
                            row.getBigDecimal("shoulder_diameter"), row.getBigDecimal("neck_diameter"),
                            row.getBigDecimal("max_pressure"), row.getBigDecimal("max_pressure_cip"),
                            row.getBigDecimal("max_pressure_saami"), row.getBigDecimal("water_capacity"),
                            row.getBoolean("water_capacity_estimated"), row.getString("primer_type"), year);
                })
                .optional();
    }

    private static CaliberCategory category(ResultSet row) throws SQLException {
        String category = row.getString("category");
        return category == null ? null : CaliberCategory.valueOf(category);
    }

    private static String normalize(String search) {
        return search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
    }

    private static String name(CaliberCategory category) {
        return category == null ? "" : category.name();
    }
}
