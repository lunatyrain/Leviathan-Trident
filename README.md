# LeviathanTrident

A legendary trident for Paper (26.2, Java 25) with a **built-in resource pack**.

- **Infinite throw** - the Leviathan never leaves your hand (like Infinity on a bow).
- **Tidal Impact** (every throw) - model-based shockwave that damages, shoves, soaks and slows enemies.
- **Whirlpool** (throw, 15s cooldown) - swirling water funnel that drags enemies in.
- **Abyssal Surge** (Shift + Right-Click, 8s cooldown) - dash anywhere, with fall-damage immunity.

## Install
1. Put `LeviathanTrident-<version>.jar` in `plugins/` and start the server once.
2. Open `plugins/LeviathanTrident/config.yml` and set `resource-pack.host` to your server's public IP/domain.
   Open the TCP port from `resource-pack.port` (default 8165) on your host/firewall.
3. `/leviathan reload`, then `/leviathan give`.

No open port? Use `resource-pack.mode: URL`: upload `plugins/LeviathanTrident/LeviathanTrident-ResourcePack.zip`
(or the zip from the GitHub release) to any host and paste the link in `resource-pack.url`.
Players who decline or fail to load the pack automatically get vanilla visuals and particles.

## Commands
`/leviathan give [player]`, `/leviathan reload`, `/leviathan pack [send [player]]` (`leviathan.admin`).

## Build
`mvn package` (JDK 25). Regenerate art with `python tools/gen_pack.py` (needs Pillow).
