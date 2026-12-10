package com.myday.activity;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** Adds five sample activities for today when the server starts with no data. */
@Component
public class SampleData implements CommandLineRunner {

    private final ActivityRepository repository;

    public SampleData(ActivityRepository repository) {
        this.repository = repository;
    }

    @Override
    public void run(String... args) {
        if (!repository.findAll().isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now();
        repository.save(new Activity("Morning workout", today, "06:00", "06:45", "olahraga", "Jog around campus", true));
        repository.save(new Activity("Statistics lecture", today, "08:00", "09:40", "kuliah", "Room RK 201", false));
        repository.save(new Activity("Group project meeting", today, "13:00", "14:00", "kerja", "Split up the tasks", false));
        repository.save(new Activity("Grocery run", today, "16:30", "17:15", "pribadi", "", false));
        repository.save(new Activity("Read journal papers", today, "20:00", "21:00", "lainnya", "", false));
    }
}
