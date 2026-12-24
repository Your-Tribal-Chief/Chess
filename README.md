# Offline Arena

Five games in one Android app: Chess, Ludo, Carrom, 8-Ball Pool and Tic Tac Toe. Play against the
computer or with friends over Bluetooth. No internet, account, ads or tracking.

| | Computer | Bluetooth players |
|---|---|---|
| Chess | Stockfish 16 (NNUE), three strengths | 2 |
| Ludo | 1 to 3 opponents, expectimax on Hard | 2 to 4 |
| Carrom | simulates its strokes in the physics engine | 2, or 4 as two teams |
| 8-Ball Pool | simulates its shots in the physics engine | 2 |
| Tic Tac Toe | full minimax with alpha-beta on Hard | 2 |

## Build

JDK 17, Android SDK 35, NDK and CMake 3.22.1:

    gradle testDebugUnitTest assembleDebug

Every push is built and tested by `.github/workflows/build.yml`, including a run through all games on
Android 7 (API 24) and Android 14 emulators. The APK is attached to the workflow run and to the
pre-release of the branch.

The Stockfish unit tests run when `STOCKFISH_BIN` and `STOCKFISH_NET` point to a host build.

## Structure

Package `com.tribalchief.offlinearena`:

- `domain/` rules interface (`GameDefinition`), match life cycle (`MatchSession`), rules texts
- `games/<game>/` state, rules, AI and screen of each game
- `core/physics/` deterministic disc and ball simulation used by Carrom and Pool
- `core/net/` Bluetooth protocol and the host and client sessions, independent of Android
- `core/bluetooth/`, `core/audio/`, `core/storage/` Android services (RFCOMM, SoundPool, DataStore, Room)
- `core/ui/` theme, shared controls, effects, game frame
- `navigation/`, `settings/` screens around the games

Multiplayer is host-authoritative. Clients send actions; the host validates them, applies them and
broadcasts the action together with the resulting state. For Carrom and Pool the phones animate the
same shot locally and then take over the host's final positions.

`ChessApp-Android.zip` is the previous Chess-only app and is not part of this build.

## Licence

GPL-3.0, because the app ships the Stockfish engine. See `licenses/README.md`.
