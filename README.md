# Dumbledore for Android

The phone companion to [Dumbledore](https://github.com/piyushshukla11/DUMBLEDORE), the local-first AI assistant for developers. Your assistant keeps running on your own computer with your own local model; this app is a remote control for it. Nothing goes through a cloud service.

- Ask questions and see what the assistant did, step by step.
- Approve or deny anything that changes something, from the phone. No answer counts as no.
- Add and finish reminders, and get a notification when one is due.
- See the assistant's plan while it works, and a note when an answer is only its best effort because it ran out of steps.
- Read what your computer's scheduled checks found (the inbox, with a notification for new items) and today's brief.
- See, read-only, the notes your assistant has saved about you. Saving and deleting notes stays on the computer.
- Review a code change as a scrollable diff before approving it.

## How it stays safe

- **Pairing is one time.** The computer shows a QR code with a one-time code that works once for five minutes. The phone gets a random token, kept encrypted with a key in the Android Keystore, excluded from backups.
- **Certificate pinning.** The computer makes its own self-signed certificate and the QR code carries its fingerprint. The app trusts exactly that certificate and nothing else, so it will not talk to any other server, even one with a "valid" certificate. Plain HTTP is never used.
- **Restricted requests.** Phone requests cannot run shell commands or control the desktop unless you start the server with `--allow-actions`, and every write still asks.
- **Revocable.** `dumbledore phone revoke <id>` on the computer cuts a phone off at once.

## Setting up

On the computer:

```bash
# not from PyPI: the "dumbledore" package there is someone else's
pipx install "dumbledore[phone] @ git+https://github.com/piyushshukla11/DUMBLEDORE.git"
dumbledore phone serve --host 0.0.0.0     # listen on your network
dumbledore phone pair                     # shows the QR code
```

Needs Dumbledore 0.19 or newer on the computer for the inbox, brief and notes; an older one still works for questions and reminders. On the phone: install the app, tap **Scan the QR code**, check the address and fingerprint, and pair. To reach your computer away from home, use a private network such as Tailscale or WireGuard; do not expose the port to the internet.

## Building

```bash
./gradlew :core:test                  # protocol library, needs only a JDK
./gradlew :app:assembleDebug          # the app, needs the Android SDK (ANDROID_HOME)
```

The project has two modules:

| Module | What it is |
| --- | --- |
| `core` | Plain Kotlin: pairing link parsing, certificate pinning, the API client. Tested on the JVM. |
| `app` | The Compose app. Only included when an Android SDK is available. |

`core` is also tested against a real `dumbledore phone serve`:

```bash
DUMBLEDORE_BIN=/path/to/dumbledore ./gradlew :core:test
```

## License

Apache-2.0. See [LICENSE](LICENSE).
