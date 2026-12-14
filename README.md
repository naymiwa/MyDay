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
    │   ├── ml/
    │   │   ├── CategoryModel.java           The category guesser (reads ml/category-model.json)
    │   │   ├── CategoryService.java         Guesses with the shared model + a person's own corrections
    │   │   ├── CategoryController.java      REST API  /api/categorize
    │   │   └── CategoryFeedback*.java       A person's corrections (database table "category_feedback")
    │   ├── journal/
    │   │   ├── JournalEntry*.java           Journal pages (table "journal_entries")
    │   │   ├── JournalImage*.java           Photos on journal pages, stored in the database (table "journal_images")
    │   │   └── JournalController.java       REST API  /api/journal
    │   └── activity/
    │       ├── Activity.java                An activity (database table "activities")
    │       ├── ActivityRepository.java      Database queries (Spring Data JPA)
    │       ├── ActivityController.java      REST API  /api/activities
    │       └── CalendarExportController.java  .ics export
    └── resources/
        ├── application.properties           Settings (port, database, logins)
        ├── ml/category-model.json           The trained model (made by ml/train.py)
        └── static/index.html                The web page
ml/                                          Python: data, training and evaluation of the model (see ml/README.md)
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
| POST   | `/api/categorize`                      | Guess the category of a title `{title}` → `{cat, confidence, suggest, scores}` |
| POST   | `/api/categorize/feedback`             | Teach the guesser `{title, cat}` (only for your own account) |
| GET    | `/api/activities/export.ics`           | Download every activity as an `.ics` calendar file |
| GET    | `/api/activities/export.ics?from=2026-12-01&to=2026-12-31` | Download only activities between two dates |
| GET    | `/api/journal`                         | Journal history, newest first (title, date, short preview, stickers, first photo) |
| GET    | `/api/journal/{id}`                    | One journal page                               |
| POST   | `/api/journal`                         | New page `{date, title, body, paper, items}`    |
| PUT    | `/api/journal/{id}`                    | Save a page                                    |
| DELETE | `/api/journal/{id}`                    | Delete a page and its photos                   |
| POST   | `/api/journal/images`                  | Upload a photo (multipart field `file`: JPEG, PNG or WebP, max 1.5 MB) → `{id}` |
| GET    | `/api/journal/images/{id}`             | A photo (only its owner can open it)           |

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

Drag a card up or down the list (on a phone: press and hold the card for a moment, then drag;
a quick swipe still scrolls the page). The time slots stay where they are and the
activities swap places: drag the 06:00 activity below the 16:30 one and it now starts at
16:30, while the ones in between move up a slot (each activity keeps its own length).
While dragging, every card already shows the time it will get.
Drop a card on a day in the calendar to move it to that day at the same time.
With the keyboard, focus a card (Tab) and press ↑ or ↓. Moving a repeating activity only moves that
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

### Smart category suggestion (machine learning)

Type an activity name and MyDay picks the category for you, with how sure it is
("Class · 87%"). If you choose another category, it learns, and the next guess for
similar titles gets better, for you only. When it is not sure enough (under 60%) it stays quiet.

It is a Naive Bayes text classifier trained on 974 synthetic labelled titles in Indonesian and
English. Cross-validated accuracy is 81.7%, against 56.8% for a keyword-rule baseline, and the
percentage shown is calibrated. The server runs it in plain Java from a 200 KB JSON file, so it
needs no extra libraries and no Python. Data, training code, results, limits and an honest note
about which numbers not to quote are in **[ml/README.md](ml/README.md)**.

### Journal

The book button in the header opens the journal. Write a page in a handwriting font
([Mali](https://fonts.google.com/specimen/Mali), free under the SIL Open Font License), pick the paper
(grid, lines, dots or plain) and decorate it with 28 stickers drawn in the MyDay style, or with photos
from your gallery. Drag a sticker or photo to move it, pull its purple corner to resize or turn it,
and tap ✕ to remove it (keyboard: arrow keys move, + and − resize, [ and ] turn, Delete removes).
All pages are kept in your history, newest first; open one to read or change it.

- Positions are saved as fractions of the page width, so a page looks the same on a phone and a laptop.
- Photos are shrunk in the browser (max 1600 px, JPEG) before uploading and stored in the database,
  because Render's disk is wiped on every deploy. Limits: 1.5 MB per photo, 10 photos per page,
  40 stickers and photos per page, 30 MB of photos per account.
- The server checks the first bytes of each upload, so only real JPEG, PNG or WebP files are stored.
- A photo can only be opened by its owner. The browser must ask the server before reusing a saved
  copy, so on a shared computer the next person never sees someone else's photos.

## Tests

```
./mvnw test
```

`CategoryModelTest` checks that the Java classifier gives the same probabilities as the Python
one; `CategoryApiTest` checks the endpoints, login and that one person's corrections never change
another person's suggestions. `JournalApiTest` checks that pages and photos are private to their
owner, that only real photos are accepted, and that removed photos are deleted.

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
