# Holy Fit 🏃‍♂️

**Holy Fit** is a minimalist Android application that tracks your daily physical activity (steps) and anchors that data to the [Nostr](https://nostr.com/) network.

Whether you're quantifying your fitness journey, proving your activity levels to the world, or just love immutable data logs, Holy Fit provides a bridge between your physical habits and your sovereign identity.

## Features

*   **Privacy-First**: Your data stays on your device unless you choose to publish it.
*   **Encrypted Sync**: Use NIP-44 to privately sync your data across your own devices using your own relays.
*   **Amber Integration**: Securely sign events using the [Amber](https://github.com/greenart7c3/Amber) signer.
*   **Open Protocol**: Data is stored as standard Nostr events (Kind `30078`).

## How it Works

Holy Fit uses Health Connect to track your steps.

### Nostr Event Structure

*   **Kind**: `30078` (App Data)
*   **Content**: Integer (Steps)
*   **Tags**:
    *   `d`: `holyfit:YYYY-MM-DD` (Ensures one unique event per day, per user).
*   **Relay Discovery**: Holy Fit attempts to fetch your write relays via NIP-65 (Kind `10002`). If none are found, it falls back to a default relay.

## Getting Started

### Prerequisites

*   An Android device.
*   The [Amber](https://github.com/greenart7c3/Amber) signer app installed.
*   Health Connect installed and permissions granted.

### Installation

1.  Clone the repository:
    ```bash
    git clone https://git.vanderwarker.family/wellbeing/holyfit-android
    cd holyfit-android
    ```
2.  Open in Android Studio and build the APK.
3.  Grant necessary permissions (Health Connect, Notifications).

## Components

*   **Android App**: The main tracking application.
*   **Web Dashboard**: A simple dashboard to view your stats.
*   **Go Relay**: A lightweight relay optimized for this app's data. [Source code](https://git.vanderwarker.family/wellbeing/holyfit-relay)

## License

This project is licensed under the Beerware License.

<a href="https://zapstore.dev/apps/naddr1qvzqqqr7pvpzp7peldn3gkv2wgeap8dag2hc9nyhs8g04ft5wnccgxhepdwfxzfeqq2xxmmd9eekxatzvyenyvewdphkc7txd96qt9dn8l"> <img src="https://blossom.vanderwarker.family/38e24d2f72ce39b02bde5699ae82343f7543697f12be6d67a51e29c7702118f9.png" alt="Get it on Zapstore" width="200" /> </a>
