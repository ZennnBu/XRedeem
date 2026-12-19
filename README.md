# XRedeem

Advanced GUI-managed redeem rewards for Paper 1.21.11 and Java 25.

## Commands
- `/redeem set <name>` — create a redeem (operator or `xredeem.admin`).
- `/redeem <name>` — claim its rewards.
- `/rd gui` — open the admin GUI.
- `/rd reload` — reload configuration and data files.
- `/rd rename <old> <new>` — rename a redeem and migrate claim history.
- `/rd delete <name>` — delete a redeem and its claim history.
- `/rd cancel` — cancel a pending chat input.

## Admin GUI
The main menu supports pagination. Each redeem has a settings menu for enable/disable, reward editing, cooldown, per-player claim limit, permission node, armor/offhand copying, command rename, and deletion.

The rewards editor supports:
- Copy the admin's current inventory into the reward list.
- Add one item from the admin's main hand.
- Left-click a reward stack to remove it.
- Right-click a reward stack to reduce its amount by one.
- Clear all saved rewards.
- Include or exclude equipped armor and offhand independently.

Inventory copying is non-destructive: it copies items and does not remove them from the admin.

## LuckPerms
XRedeem uses Bukkit's permission API; LuckPerms is not a hard dependency.
Example:
```
/lp group VIP permission set redeem.vip true
```
Set the VIP redeem's permission node to `redeem.vip` and leave permission checks enabled.

## Configuration
- `config.yml`: global feature switches, defaults, GUI titles, messages, sounds, world blacklist and overflow behavior.
- `redeems.yml`: per-redeem settings and serialized reward items.
- `data.yml`: UUID-based claim counts and last-claim timestamps.
- `plugin.yml`: commands and admin permission.

All messages are configurable, including first claim, repeat claim, claim-limit failure, cooldown failure, permission failure, disabled redeem, and inventory-full messages. Color codes use `&`. Cooldowns use seconds; max claims `0` means unlimited.

## Build
Use JDK 25 and Gradle 9.2.1:
```
gradle build
```
The JAR is output to `build/libs/XRedeem-1.1.0.jar`. GitHub Actions builds and uploads the artifact.
