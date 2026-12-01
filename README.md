# CodeforcesAI

Codeforces AI Companion combines a Spring Boot backend, SQLite storage, a
pure-Java perceptron, and a Chromium Manifest V3 side-panel extension.

## Requirements

- JDK 25
- Maven
- Chrome or Edge

## Run the backend

From `backend/`, run the tests and start the application:

```powershell
mvn test
mvn spring-boot:run
```

The backend listens on port `8081`. Verify it at
`http://localhost:8081/api/health`; a healthy response includes
`{"status":"UP","database":"SQLite OK"}`. SQLite data is stored in
`backend/data/cfai.db`.

## Load the browser extension

Open `chrome://extensions` or `edge://extensions`, enable Developer mode, and
choose **Load unpacked** to select the `browser-extension/` folder. Open a
Codeforces page and the extension side panel. Use **Sync** to import user data,
then **Train Perceptron** from the Model tab.

The extension connects to `http://localhost:8081/api`. The configured default
Codeforces handle is `Sumanth_019`; it can be changed in the extension sidebar.
