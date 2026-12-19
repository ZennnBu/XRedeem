# XRedeem

Advanced GUI-managed redeem rewards for Paper 1.21.11 and Java 25.

## Commands
- `/redeem set <name>` — create a redeem (operator or `xredeem.admin`).
- `/redeem <name>` — claim its rewards.
- `/rd gui` — open the admin GUI.
- `/rd reload` — reload configuration files.
- `/rd rename <old> <new>` — rename a redeem and carry claim records across.

## GUI workflow
1. Create a redeem with `/redeem set unstable`.
2. Put the reward items in your inventory.
3. Open `/rd gui` and select the redeem.
4. Choose **Save Items From Inventory**.
5. Configure enabled state, permission requirement, cooldown, claim limit, armor copying, and command name.

## LuckPerms
XRedeem uses Bukkit's permission API, so it works with LuckPerms without a hard dependency:
```
/lp group VIP permission set redeem.vip true
```
A player in the VIP group can then use `/redeem vip` if that redeem's permission requirement is enabled.

## Configuration
- `config.yml` — global settings, worlds, sounds, overflow handling, and all player/admin messages.
- `redeems.yml` — per-redeem enabled state, rewards, permission, cooldown, claim limit, and inventory-copy options.
- `data.yml` — UUID-based claim counts and timestamps.
- `plugin.yml` — command and permission metadata.

Cooldowns are configured in seconds. A claim limit of `0` means unlimited claims. A cooldown of `0` disables cooldown. The first successful claim, later successful claims, claim-limit failures, cooldown failures, and permission failures each have separate configurable messages.

## Build
Run `gradle build` with JDK 25. The JAR is created in `build/libs/`. GitHub Actions builds the JAR on pushes and manual workflow dispatch.
