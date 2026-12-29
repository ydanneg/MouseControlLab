# Project knowledge base

## Interpreting input traces

- **Simulator** provides synthetic traces with fixed or variable motion and timing. Use the timeline to inspect when each virtual step completed.
- **Software** shows commanded steps in Path and sampled Windows cursor positions in Timeline. The timeline includes any physical mouse movement during the run, and its sample gaps reflect polling and scheduling.
- **Hardware** sends one bounded relative step to the connected device per test. Run it on a controlled desktop or in a dedicated input test window.

When comparing traces, record the mode and profile settings. Keep commanded motion, completed simulator steps, and sampled cursor positions distinct: each measures a different part of the input path.
