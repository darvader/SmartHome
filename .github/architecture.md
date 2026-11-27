# Project Architecture Guidelines

## Project Structure

### Main App Module (`app`)
- **Package**: `com.darvader.smarthome`
- **Key Activities**:
  - `SmartHomeActivity` - Main entry point with hotspot creation and device controls
  - `LiveScoreActivity` - Displays live sports scores with WebSocket connectivity
  - `ScoreboardActivity` - Manual scoreboard control for LED matrix
  - `LedMatrixActivity` - Main LED matrix control interface
  - Other matrix activities (Timer, Counter, Animations, etc.)

### LiveScore Module (`livescore`)
- **Package**: `com.darvader.livescore`
- **Purpose**: Library module that provides LiveScore and Scoreboard functionality
- **Dependencies**: Uses api dependency on the main app module to expose shared activities

## Module Dependencies
```gradle
// In livescore module
api project(':app')
```

## Architecture Patterns

### Activity Communication
- Activities communicate through companion object references
- Use static references for cross-activity communication
- Example: `LiveScoreActivity.scoreboardActivity` for accessing ScoreboardActivity

### Service Layer Architecture
- **MatchDataService**: Handles HTTP requests for match data
- **MatchManager**: Processes and manages match state
- **LiveScoreWebSocketManager**: Handles real-time WebSocket connections
- **LedMatrix**: Core LED matrix control logic

### Data Flow
1. `LiveScoreSession` (process-wide singleton) owns region, selected match, `MatchManager` and the WebSocket
2. MatchDataService fetches initial data via HTTP (reloaded every 10 minutes and after reconnects)
3. MatchManager parses and stores match data
4. WebSocket (OkHttp, auto-reconnect with backoff) provides real-time updates
5. `LiveScoreSession` sends the selected match to the LED matrix and notifies `LiveScoreSession.Listener`s (activities, service)
6. `LiveScoreService` (foreground service, type `connectedDevice`) keeps the session running in the background with a wake lock and Wi-Fi lock; region, match and matrix address are stored in SharedPreferences so a restarted service resumes

### SAMS backend
- REST `https://backend.sams-ticker.de/live/indoor/tickers/{tvv|dvv}` and WebSocket `wss://backend.sams-ticker.de/indoor/{tvv|dvv}`
- Both require the header `Origin: https://{tvv|dvv}.sams-ticker.de`, otherwise CloudFront answers 403

## Key Classes & Patterns
- **LedMatrix.kt** - Core LED matrix control logic
- **Match.kt, League.kt, MatchSet.kt** - Data models for sports scores
- **WebSocket Integration** - Real-time score updates from backend
- **Activity Communication** - Activities communicate through companion object references

## Development Notes
- LiveScoreActivity and ScoreboardActivity are views over `LiveScoreSession`; they do not own the live data
- The live score keeps running after the screens close until "Stop" is tapped in its notification
- LED matrix operations are centralized in the LedMatrix class
- The livescore module acts as a library that exposes LiveScore functionality
