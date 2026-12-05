# LeviathanTrident

A legendary trident for Paper (26.2, Java 25) with a separate resource pack (the plugin does **not** load or send any pack).

- **Infinite throw** - the Leviathan never leaves your hand (like Infinity on a bow).
- **Tidal Impact** (every throw) - a triple-claw water slash erupts where the trident lands (20-frame animation, 2 s) and damages, shoves, soaks and slows enemies.
- **Flight visuals** - three water swooshes spiral around the trident as it flies, plus the water streak behind it.
- **Whirlpool** (throw, 15s cooldown) - swirling water funnel that drags enemies in.
- **Abyssal Surge** (Shift + Right-Click, 8s cooldown) - dash anywhere, with fall-damage immunity.

## Install
1. Put `LeviathanTrident-<version>.jar` in `plugins/` and start the server.
2. Install the resource pack on the server yourself (`server.properties` `resource-pack=` + `resource-pack-sha1=`,
   or your own pack plugin). Use `LeviathanTrident-ResourcePack.zip` or a combined pack.
3. `/leviathan give`.

## Commands
`/leviathan give [player]`, `/leviathan reload` (`leviathan.admin`).

## Build
`mvn package` (JDK 25). The pack lives in `resourcepack/`; regenerate it with `python tools/gen_pack.py` (needs Pillow + numpy). The slash frames and swoosh are procedural (`tools/gen_slash.py`; run it directly for a preview sheet).
