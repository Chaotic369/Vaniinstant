# Fix: start actions without waiting

- Gemini Live ends your turn after 120 ms of silence (was at least 800 ms), sends 20 ms audio frames,
  and is told to call the first tool at once. The Silence slider no longer delays Gemini Live.
- On-device / Android recogniser is asked to end speech after 150 ms (some phones ignore this).
- Trade-off: a pause mid-sentence can split one request into two.

Not compiled or device-tested.
