package com.myday.activity;

import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Temporary storage kept in memory: data is lost when the server stops.
 *
 * Database step (later): delete this class and replace it with
 *
 *   public interface ActivityRepository extends JpaRepository<Activity, Long> {
 *       List<Activity> findBySeriesId(String seriesId);
 *   }
 *
 * The method names below (findAll, findById, findBySeriesId, save, saveAll,
 * existsById, deleteById, deleteAll) match Spring Data JPA's,
 * so the controller does not need to change.
 */
@Repository
public class ActivityRepository {

    private final Map<Long, Activity> store = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1);

    public List<Activity> findAll() {
        List<Activity> all = new ArrayList<>(store.values());
        all.sort(Comparator.comparing(Activity::getDate).thenComparing(Activity::getStart));
        return all;
    }

    public Optional<Activity> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    public List<Activity> findBySeriesId(String seriesId) {
        return findAll().stream().filter(a -> Objects.equals(a.getSeriesId(), seriesId)).toList();
    }

    public Activity save(Activity activity) {
        if (activity.getId() == null) {
            activity.setId(nextId.getAndIncrement());
        }
        store.put(activity.getId(), activity);
        return activity;
    }

    public List<Activity> saveAll(Iterable<Activity> activities) {
        List<Activity> saved = new ArrayList<>();
        for (Activity a : activities) {
            saved.add(save(a));
        }
        return saved;
    }

    public boolean existsById(Long id) {
        return store.containsKey(id);
    }

    public void deleteById(Long id) {
        store.remove(id);
    }

    public void deleteAll(Iterable<Activity> activities) {
        for (Activity a : activities) {
            store.remove(a.getId());
        }
    }
}
