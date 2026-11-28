package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Names for the data of one user, for select boxes and lists. Everything is looked up with the owner. */
@Component
public class UserDataLookup {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final RifleRepository rifleRepository;
    private final LoadRepository loadRepository;
    private final CasingRepository casingRepository;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final MasterDataLookup lookup;

    public UserDataLookup(RifleRepository rifleRepository, LoadRepository loadRepository,
                          CasingRepository casingRepository, BulletRepository bulletRepository,
                          PowderRepository powderRepository, MasterDataLookup lookup) {
        this.rifleRepository = rifleRepository;
        this.loadRepository = loadRepository;
        this.casingRepository = casingRepository;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.lookup = lookup;
    }

    /** The rifles of the user sorted by name: id to "name (caliber)". */
    public Map<UUID, String> rifles(AppUser user) {
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, String> names = new LinkedHashMap<>();
        rifleRepository.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(Rifle::getName, String.CASE_INSENSITIVE_ORDER))
                .forEach(rifle -> names.put(rifle.getId(),
                        rifle.getName() + " (" + calibers.get(rifle.getCaliber()) + ")"));
        return names;
    }

    /**
     * What tells these loads apart: id to "42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr, Lapua 6.5 Creedmoor",
     * weights in the unit of the user.
     */
    public Map<UUID, String> loads(AppUser user, Collection<Load> loads) {
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, Powder> powders = powderRepository.findAll().stream()
                .collect(Collectors.toMap(Powder::getId, Function.identity()));
        Map<UUID, Bullet> bullets = bulletRepository.findAll().stream()
                .collect(Collectors.toMap(Bullet::getId, Function.identity()));
        Map<UUID, Casing> casings = casingRepository.findAll().stream()
                .collect(Collectors.toMap(Casing::getId, Function.identity()));

        Map<UUID, String> names = new HashMap<>();
        for (Load load : loads) {
            Powder powder = powders.get(load.getPowder());
            Bullet bullet = bullets.get(load.getBullet());
            Casing casing = casings.get(load.getCasing());
            names.put(load.getId(), unit.format(load.getPowderCharge()) + " " + unit.getSymbol() + " "
                    + manufacturers.get(powder.getManufacturer()) + " " + powder.getName() + ", "
                    + manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                    + unit.format(bullet.getWeight()) + " " + unit.getSymbol() + ", "
                    + manufacturers.get(casing.getManufacturer()) + " " + calibers.get(casing.getCaliber()));
        }
        return names;
    }

    /** All loads of the user: id to its name as in {@link #loads(AppUser, Collection)}, sorted by that name. */
    public Map<UUID, String> loads(AppUser user) {
        Map<UUID, String> names = loads(user, loadRepository.findByOwner(user.getId()));
        return names.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }

    /**
     * What tells these cartridge batches apart: id to "01.11.2026, 20 Stück, 42.5 gr Vihtavuori N555, ...".
     * The batches must belong to the user.
     */
    public Map<UUID, String> batches(AppUser user, Collection<CartridgeBatch> batches) {
        if (batches.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> loads = loads(user, loadRepository.findByOwnerAndIdIn(user.getId(),
                batches.stream().map(CartridgeBatch::getLoad).distinct().toList()));
        Map<UUID, String> names = new HashMap<>();
        batches.forEach(batch -> names.put(batch.getId(), DATE.format(batch.getLoadedOn()) + ", "
                + batch.getQuantity() + " Stück, " + loads.get(batch.getLoad())));
        return names;
    }
}
