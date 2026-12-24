# Third-party notices

| Component | Version | Licence | Where |
|---|---|---|---|
| Stockfish | sf_16, commit 68e1e9b3811e16cad014b590d7443b9063b3eb52, unmodified | GPL-3.0 | `app/src/main/cpp/stockfish` (complete source, `Copying.txt`, `AUTHORS`) |
| Stockfish network nn-5af11540bbfe.nnue | | CC0 | `app/src/main/assets`, from github.com/official-stockfish/networks |
| Red Hat Display, Red Hat Text | | SIL OFL 1.1 | `app/src/main/res/font`, licence in `licenses/RedHat-OFL.txt` |

Stockfish is built from this source by `app/src/main/cpp/CMakeLists.txt` and runs as a separate
process that the app talks to over UCI. Because the APK contains it, the app as a whole is
distributed under GPL-3.0 (see `LICENSE`).

Chess pieces, boards, icons and sounds were made for this app.
