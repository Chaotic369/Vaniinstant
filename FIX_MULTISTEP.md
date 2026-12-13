# Fix: "open <app> <task>" keeps going after the instant open

- In No wait mode, Gemini's calls are no longer all answered "already done" after an instant action;
  only the exact duplicate is skipped, so the remaining steps (e.g. create a group) run.
- A failed instant step is no longer marked done; Gemini can retry it.

Not compiled or device-tested.
