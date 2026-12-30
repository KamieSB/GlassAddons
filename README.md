# Glass Addons

QoL and dopamine mod for hypixel skyblock mining. Highlights + shows how many blocks each vein has (Toggle with G). Main feature is custom effects on pristine procs (Coins spilling from the broken block + shows how much coins you got from said vein) to make mining more dopamine inducing. There's also grandma wolf-like combo but for mining blocks, and skill based efficiency meter inspired by devil may cry which will help you know whether you're mining correctly or not. Everything is customisable.

Client-side Fabric mod for Minecraft 26.2.

Preview: https://youtu.be/ePWdHVEzhrg

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 26.2 and put [Fabric API](https://modrinth.com/mod/fabric-api) in your `mods` folder.
2. Download `glass-addons-<version>.jar` from the Releases page and put it in your `mods` folder.
3. In game, press **G** to turn the whole mod on or off. All settings are in the mod's menu (Mod Menu, or its key binding).

## What's in it

- **Highlights** for gemstones and other mining blocks, with vein sizes. They have their own switch in the menu; everything else keeps working without them.
- **Pristine procs** burst into coins and gems with their coin value, with sounds that grow with the proc.
- **Gemstone combo** and a **style meter** that rates how cleanly you mine.
- **Powder mining** (Crystal Hollows): treasure chests you dig up burst into coins and crystals with their Gemstone Powder on top. Your powder buff (detected, or typed in) and 2x Powder are taken into account, so rarer powder rolls get bigger bursts and sounds. Chests have their own look, text and sound settings, and a themed sound when one spawns. Plus a separate **hardstone combo** that counts your breaks and chests, and options to hide highlights and the gemstone meters while you powder mine.
- **Mithril**: a small popup above each block with roughly how much Mithril Powder it gave (Mining Spread included), and optional break sounds. The estimate gets better while you mine if your powder total is visible (Powders in `/widget`).
- **Proc tracker**: gemstones mined, how often each proc size and Gemstone Spread happen, and coins.
- **Your own packs**: sounds, coin / gem pictures and rank icons (`.png`). Two example icon packs are put in `config/glassaddons/iconpacks` for you to copy.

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
