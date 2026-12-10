# MyDay

A daily schedule tracker: add, edit, complete and delete activities.
Built with **Java 21 + Spring Boot 3** (backend) and plain HTML/CSS/JavaScript (frontend).

## Project structure

```
MyDay/
├── pom.xml                                  Maven project file (dependencies)
└── src/main/
    ├── java/com/myday/
    │   ├── MyDayApplication.java            Starts the app
    │   └── activity/
    │       ├── Activity.java                Data model + input checks
    │       ├── ActivityRepository.java      Storage (in memory for now)
    │       ├── ActivityController.java      REST API  /api/activities
    │       └── SampleData.java              5 sample activities on start
    └── resources/
        ├── application.properties           Settings (port, database later)
        └── static/index.html                The web page
```

## API

| Method | URL                         | What it does              |
|--------|-----------------------------|---------------------------|
| GET    | `/api/activities`           | List all activities       |
| GET    | `/api/activities?date=2026-12-10` | Activities on one day |
| POST   | `/api/activities`           | Add an activity           |
| PUT    | `/api/activities/{id}`      | Edit / mark as done       |
| DELETE | `/api/activities/{id}`      | Delete an activity        |

Example body:

```json
{ "title": "Statistics lecture", "date": "2026-12-10", "start": "08:00", "end": "09:40", "cat": "kuliah", "note": "Room RK 201", "done": false }
```

Categories: `kuliah` (Class), `kerja` (Work), `pribadi` (Personal), `olahraga` (Exercise), `lainnya` (Other).

## Run it

Needs Java 21 (JDK).

**IntelliJ IDEA (easiest):** File → Open → choose the project folder → wait for Maven to load →
open `MyDayApplication.java` → click the green ▶ next to `main`.

**Command line (no Maven install needed, uses the Maven Wrapper):**

Windows (PowerShell, inside the project folder):

```
.\mvnw.cmd spring-boot:run
```

macOS / Linux:

```
./mvnw spring-boot:run
```

The first run downloads Maven and the libraries automatically (needs internet).

Then open http://localhost:8080

## Note

Data is stored in memory, so it resets when the server stops.
Next step: connect a database (MySQL/PostgreSQL) with Spring Data JPA —
see the comments in `Activity.java`, `ActivityRepository.java` and `application.properties`.
