# MyDay

A daily schedule tracker: add, edit, complete and delete activities.
Built with **Java 21 + Spring Boot 3** (backend), **PostgreSQL** (database) and plain
HTML/CSS/JavaScript (frontend). Everyone signs up with their own account and only sees
their own schedule.

To put MyDay online (Render + Neon), follow **[DEPLOY.md](DEPLOY.md)**.

## Project structure

```
MyDay/
├── pom.xml                                  Maven project file (dependencies)
├── Dockerfile                               How Render builds and runs the app
├── render.yaml                              Render Blueprint (one-click setup)
└── src/main/
    ├── java/com/myday/
    │   ├── MyDayApplication.java            Starts the app
    │   ├── account/
    │   │   ├── Account.java                 An account (email, name, password hash)
    │   │   ├── AccountRepository.java       Accounts table
    │   │   ├── AuthController.java          Sign up / log in / log out  /api/auth
    │   │   ├── CurrentAccount.java          Who is logged in for this request
    │   │   └── SecurityConfig.java          Which URLs need a login, passwords (BCrypt)
    │   └── activity/
    │       ├── Activity.java                An activity (database table "activities")
    │       ├── ActivityRepository.java      Database queries (Spring Data JPA)
    │       ├── ActivityController.java      REST API  /api/activities
    │       └── CalendarExportController.java  .ics export
    └── resources/
        ├── application.properties           Settings (port, database, logins)
        └── static/index.html                The web page
```

## API

All `/api/activities` URLs need a logged-in account and only use that account's activities.

| Method | URL                                    | What it does                                   |
|--------|----------------------------------------|------------------------------------------------|
| POST   | `/api/auth/register`                   | Create an account `{name, email, password}` and log in |
| POST   | `/api/auth/login`                      | Log in `{email, password}`                     |
| POST   | `/api/auth/logout`                     | Log out                                        |
| GET    | `/api/auth/me`                         | The logged-in account (401 if logged out)      |
| PUT    | `/api/auth/me/avatar`                  | Change the profile picture `{avatar}`: `bunny`, `bear`, `squirrel`, `cat`, `chef`, `bow` or `""` (initial letter) |
| GET    | `/api/activities`                      | List all activities                            |
| GET    | `/api/activities?date=2026-12-10`      | Activities on one day                          |
| POST   | `/api/activities`                      | Add an activity (or a repeating series)        |
| POST   | `/api/activities/bulk`                 | Put deleted activities back (Undo)             |
| PUT    | `/api/activities/{id}?scope=one`       | Edit one activity / mark as done               |
| PUT    | `/api/activities/{id}?scope=all`       | Edit every activity in the same series         |
| DELETE | `/api/activities/{id}?scope=one`       | Delete one activity                            |
| DELETE | `/api/activities/{id}?scope=all`       | Delete every activity in the same series       |
| GET    | `/api/activities/export.ics`           | Download every activity as an `.ics` calendar file |
| GET    | `/api/activities/export.ics?from=2026-12-01&to=2026-12-31` | Download only activities between two dates |

POST, PUT and bulk return a list of the activities that were saved.

Example body:

```json
{ "title": "Statistics lecture", "date": "2026-12-10", "start": "08:00", "end": "09:40", "cat": "kuliah", "note": "Room RK 201", "done": false }
```

Categories: `kuliah` (Class), `kerja` (Work), `pribadi` (Personal), `olahraga` (Exercise), `lainnya` (Other).

### Repeating activities

Add `"repeat"` (`daily`, `weekly` or `monthly`) and `"repeatUntil"` (a date, at most 1 year after `"date"`):

```json
{ "title": "Gym", "date": "2026-12-10", "start": "18:00", "cat": "olahraga", "repeat": "weekly", "repeatUntil": "2027-12-10" }
```

The server saves one activity per date, all with the same `seriesId`, so each one can be
marked done on its own and the whole series can be edited or deleted together.
A monthly repeat on the 29th–31st falls on the last day of shorter months.

### Week or month calendar

Use the **Week / Month** switch above the calendar. Month shows the whole month (weeks start
on Monday, days of other months are greyed) with up to 3 dots per day in the colors of that
day's categories. The arrows move by a week or a month, clicking a day opens its schedule,
and you can drop a dragged activity on any day. The choice is remembered in the browser.
On a phone, the Today button lives in the bottom menu.

### Moving activities (drag and drop)

Drag the ⠿ handle on a card up or down the list. The time slots stay where they are and the
activities swap places: drag the 06:00 activity below the 16:30 one and it now starts at
16:30, while the ones in between move up a slot (each activity keeps its own length).
While dragging, every card already shows the time it will get.
Drop a card on a day in the week strip to move it to that day at the same time.
With the keyboard, focus ⠿ and press ↑ or ↓. Moving a repeating activity only moves that
one date. Every move can be undone.

### Focus timer (Pomodoro)

Click the clock button at the top. Focus for 25 minutes, then take a 5-minute break; after
4 focus rounds you get a long break (choose 15, 20, 25 or 30 minutes).
While you focus, a cat in glasses reads and turns a page every 11 seconds; on breaks it
closes the book. A soft chime plays when a timer ends (made in the browser with the Web
Audio API, so there is no sound file), and the countdown shows on the clock button and in
the browser tab title. You can pause, reset, skip, turn the sound off, or let the next timer
start by itself. The timer is saved in the browser (localStorage), so it keeps going after
a reload, and it counts how many pomodoros you finished today.

### Export to Google Calendar (.ics)

Click the calendar-download button at the top, choose everything, the week shown or your own
dates, then **Download .ics**. In Google Calendar open ⚙ Settings → **Import & export**,
choose `myday.ics` and click **Import**. Times are exported without a time zone, so Google
Calendar uses your calendar's own time zone (08:00 stays 08:00). An activity without an end
time becomes a 1-hour event.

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

Then open http://localhost:8080 and sign up.

On your laptop no database needs to be installed: MyDay keeps a small H2 database file in
the `data` folder (ignored by git). Online it uses PostgreSQL; the connection is set with the
environment variables `JDBC_DATABASE_URL`, `DB_USERNAME` and `DB_PASSWORD` (see DEPLOY.md).
Tables are created automatically on start.
