# Fix: Vani's spoken reply stops and starts (stutters)

Causes found and fixed (assistant/Triggers.kt, assistant/LocalLive.kt):

1. Gemini Live: each audio chunk was re-checked against the transcript gate, so the gate flipping
   mid-sentence dropped chunks. Now the gate is checked once per reply and the reply plays to the end.
2. Gemini Live: Vani's own echo in the mic made Gemini send "interrupted", which cut the reply.
   While Vani talks, only a loud close voice goes up to Gemini, and an "interrupted" with no loud
   voice is ignored. Tunable: LOUD_MIC in Triggers.kt (0.40).
3. Gemini Live: the player waited for the action chain before EVERY chunk. Now it waits only at the
   start of an utterance, plus 150 ms of audio buffering so network jitter cannot starve the player.
4. Fastest (Local): any recognised word within 20 s of a request cut the TTS (its own voice
   misheard). Now only "stop" or the wake word cuts it.

Not compiled or device-tested.
