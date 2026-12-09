# Glass Addons

QoL and dopamine mod for hypixel skyblock mining. Highlights + shows how many blocks each vein has (Toggle with G). Main feature is custom effects on pristine procs (Coins spilling from the broken block + shows how much coins you got from said vein) to make mining more dopamine inducing. There's also grandma wolf-like combo but for mining blocks, and skill based efficiency meter inspired by devil may cry which will help you know whether you're mining correctly or not. Everything is customisable.

Client-side Fabric mod for Minecraft 26.2.

Preview: https://youtu.be/ePWdHVEzhrg

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 26.2 and put [Fabric API](https://modrinth.com/mod/fabric-api) in your `mods` folder.
2. Download `glass-addons-<version>.jar` from the Releases page and put it in your `mods` folder.
3. In game, press **G** to toggle the highlights. All settings are in the mod's menu (Mod Menu, or its key binding).

## Build from source

Needs JDK 25.

```
./gradlew build
```

On Windows use `gradlew.bat build`. The mod jar ends up in `build/libs/`.

Game tests (they start a real game client):

```
./gradlew runClientGameTest
```

## Credits

- Author: Kamie
- Dog and cat emoji: [Twemoji](https://github.com/twitter/twemoji) by Twitter, Inc and contributors, [CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- MP3 decoding for sound packs: JLayer 1.0.1 (LGPL 2.1), bundled in the jar.

## License

[MIT](LICENSE), except the third-party content listed above, which keeps its own license.
