<div align="center">

# J2KPerms

[English](README.md) · [Русский](README.ru.md)

**Paper rank and permission manager with visual editors, inheritance, temporary access and player titles.**

[![Build](https://github.com/twiks228/J2KPerms/actions/workflows/build.yml/badge.svg)](https://github.com/twiks228/J2KPerms/actions/workflows/build.yml)
![Java](https://img.shields.io/badge/JDK-21-187F86)
![Paper](https://img.shields.io/badge/Paper-1.21.4_API-3959A3)
![Version](https://img.shields.io/badge/version-0.9.1-7953BD)

[Download J2KPerms-0.9.1.jar](https://github.com/twiks228/J2KPerms/releases/download/v0.9.1/J2KPerms-0.9.1.jar) · [Releases](https://github.com/twiks228/J2KPerms/releases) · [YAML](src/main/resources) · [Issues](https://github.com/twiks228/J2KPerms/issues)

</div>

**Compatibility.** Targets Java 21. Startup verified on RiftCore 26.4.1 (Paper, Java 25). This smoke test does not cover all in-game behavior.

## What changed

Use `/j2k help 1` for the overview, `2` for permissions, `3` for assignments, `4` for group management and `5` for diagnostics. Help follows Mayak’s `/lang` selection when available. Installing NexItems adds its nodes to the permissions catalog.

Button translations are in [labels.properties](src/main/resources/labels.properties). Some dynamic messages remain in Russian. Windows users can run build.cmd.



Build a rank in the inventory editor, preview its permissions and assign it to players. [Mayak](https://github.com/twiks228/Mayak) can display group tags and apply group limits.

## Compatibility

**Target:** Paper for Minecraft Java Edition 1.21.4. The plugin declares API 1.21.4 and requires Java 21 or later. Use the Java version required by your server (Java 21 for Paper 1.21.4, Java 25 for Paper 26.1+).

| Server | Support |
| --- | --- |
| Paper 1.21.4 | Build target. No in-game validation for this release |
| Later Paper, Purpur and RiftCore | Candidates for testing on a staging server. No verified upper version limit |
| Older than 1.21.4 | Below the declared API version |
| Spigot / CraftBukkit | Paper AsyncChatEvent required |
| Folia, Fabric, Forge, Velocity, BungeeCord | Unsupported. Install on the Paper backend behind a proxy |

The language links above switch documentation only. The in-game interface is primarily Russian. This version has no global English language switch.

## Install

1. Build the JAR below. GitHub’s source archives are for developers.
2. Stop the server and back up existing plugin data and databases.
3. Put one copy of `J2KPerms-0.9.1.jar` in `plugins/` and remove older copies of the same plugin.
4. Start Paper and check the log. Try `/j2k me` and, as an administrator, `/j2k`.

Edit the generated files in `plugins/J2KPerms/`. The [bundled templates](src/main/resources) are defaults for new installations. Merge example keys into existing YAML sections and use spaces for indentation.

## Commands

| Command | Purpose |
| --- | --- |
| `/j2k me` | View your rank, expiration and permissions |
| `/donate` | Compare public groups and quotas without payments |
| `/titles` | Select or remove an unlocked title |
| `/j2k` | Open the administrator dashboard |
| `/j2k settings` | Inspect settings and recent permission changes |
| `/prefix Steve &6[Leader]` | Set a personal tag |
| `/prefix Steve clear` | Restore the group tag |
| `/j2k reload` | Reload settings |

Administration requires `j2k.admin`, granted to operators by default. Keep it out of public groups.

### Create a builder rank

In `/j2k` open Groups → Create group. Enter `builder`, choose a template, color and icon, then confirm. Open the group to add permissions. The catalog groups registered Bukkit permissions by their first segment. Enter dynamic permissions manually if they are missing.

Use the quota buttons to adjust homes, claims, listings and orders. Click the label to reset a direct limit. Personal quotas take priority over the primary group. The preview ignores operator status and personal permissions without changing your actual group.

Alternatively, run these commands. Skip the first line if you already created the group. Replace Steve with a known player.

```text
/j2k create builder
/j2k node builder allow mayak.homes.10
/j2k node builder allow mayak.claims.4
/j2k node builder allow j2k.title.builder
/j2k set Steve builder
/j2k check Steve mayak.homes.10
```

A permission is a key checked by a plugin. Mayak interprets `mayak.homes.10` as a ten-home quota. The commands themselves come from Mayak.

| Rule | Example | Effect |
| --- | --- | --- |
| Allow | `/j2k node vip allow j2k.chat.color` | Grant colored chat |
| Deny | `/j2k node vip deny j2k.chat.color` | Explicitly deny it |
| Remove | `/j2k node vip remove j2k.chat.color` | Clear the rule so other permissions and inheritance apply |
| Check | `/j2k check Steve j2k.chat.color` | Inspect the result and source |

## Configuration

| File | Settings |
| --- | --- |
| [config.yml](src/main/resources/config.yml) | Groups, weights, parents, tags and change limits |
| [designer.yml](src/main/resources/designer.yml) | Palette, templates, permission catalog, titles and comparison menu |
| [interface.yml](src/main/resources/interface.yml) | Menu styling |
| [network.yml](src/main/resources/network.yml) | Storage mode and MySQL |
| [plugin.yml](src/main/resources/plugin.yml) | Command and dependency declarations |

Merge this rank into the existing groups section of config.yml. Keep the default, vip and premium groups.

```yaml
groups:
  architect:
    weight: 30
    parents: [vip]
    prefix: '&3[Architect] &f'
    suffix: ''
    icon: BRICKS
    public: true
    nodes: [mayak.homes.20, j2k.title.builder]
```

Set `public: false` to hide one group. To disable the comparison menu and customize titles, edit designer.yml

```yaml
donate-enabled: false
colors: ['25D9CD', '5C98FF', 'FFFFFF']
titles:
  player: '&7[Traveler]'
  builder: '&a[Builder]'
  hero: '&6[Hero]'
```

Run `/j2k reload`. Everyone can use the player title. Grant hero with `/j2k node vip allow j2k.title.hero`. The settings menu shows the latest 500 successful changes.

### Optional icons

[Download RiftIcons for 26.4.1](extras/RiftIcons/RiftIcons-26.4.1.zip) · [Generator source](extras/RiftIcons/IconBuilder.java)

Enable the pack on compatible clients before setting `icons-enabled: true` in designer.yml. Glyphs U+E201 through U+E203 correspond to default, vip and premium. Keep `{tag}` in Mayak’s display.yml. Check font conflicts if icons appear as squares. The resource pack version is independent of the plugin API.

To regenerate the pack, create an outputs directory at the project root and run `java extras/RiftIcons/IconBuilder.java`. This is optional.

### Network

Use `mode: local` for local files. For shared MySQL use one `publisher` and set other servers to `replica` with the same network and database. The default interval is 15 seconds. Back up existing data first. Vault and PlaceholderAPI are optional integrations.

## Build

Install a JDK 21 or newer. Check both `java -version` and `javac -version`. The wrapper downloads Maven 3.9.11 and dependencies on the first run. Each project builds independently.

```sh
git clone https://github.com/twiks228/J2KPerms.git
cd J2KPerms
```

| Platform | Command from the directory containing pom.xml |
| --- | --- |
| Windows PowerShell | `.\mvnw.cmd clean package` |
| macOS / Linux | `sh ./mvnw clean package` |
| System Maven | `mvn clean package` |

Output: **`target/J2KPerms-0.9.1.jar`**. The project compiles against Spigot API 1.21.4 with Java release 21. [GitHub Actions](https://github.com/twiks228/J2KPerms/actions) also produces build artifacts.

## Troubleshooting

- If Maven reports an unsupported release, check the JDK used by the wrapper with the `-v` option and correct JAVA_HOME.
- For dependency errors check Maven Central, Spigot, JitPack and ExtendedClip connectivity, then retry with `-U`.
- For startup errors check the first exception in `logs/latest.log`. Include the server build, plugin version, Java version and reproduction steps in your issue. Remove passwords, webhook URLs and player data before sharing logs.
