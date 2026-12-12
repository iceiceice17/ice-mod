# ICE 26.3

A client-side Fabric mod for **Hypixel SkyBlock** on **Minecraft 26.3**: quality-of-life features, HUDs, solvers and profit trackers.

## Requirements

| | Version |
|---|---|
| Minecraft | 26.3 |
| Fabric Loader | 0.19.5+ |
| [Fabric API](https://modrinth.com/mod/fabric-api) | 0.166.2+26.3 |
| [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin) | 1.14.2+kotlin.2.4.21 |
| Java | 25 |

## Installation

1. Install Fabric Loader for Minecraft 26.3.
2. Put `ice-26.3-v1.0.0.jar`, Fabric API and Fabric Language Kotlin into your `mods` folder.
3. Start the game and type `/ice`.

## Commands

| Command | What it does |
|---|---|
| `/ice` | Opens the settings menu |
| `/ice hud` | HUD position editor: drag to move, scroll to resize, `R` resets, `Esc` goes back |
| `/ice sound` | Alert sounds: your own `.ogg` files or game sounds |
| `/ice update` | Checks for a new version now |
| `/ice wp add` / `/ice wp remove` | Adds or removes a waypoint |
| `/ice posmsg add at` / `add in` / `remove` / `list` / `clear` | Positional messages |
| `/ice requeue cancel` | Cancels a pending requeue |
| `/ice perf` | Shows a short performance report |
| `/profit` | Opens the profit trackers (Session / Total) |

## Features

Every new feature is **off by default**. Turn on what you need in `/ice`.

- **Farming:** garden teleport keybinds, Farming QoL, a visitor HUD and visitor reward blocking (including a Brass value check), event timers, Farming Fortune display, Pest display and Pest cooldown, Sprayonator cooldown, Squeaky Mousemat helper, DNA Analyzer solver.
- **Mining:** Mining QoL, Crystal Nucleus, Structure Finder, Scatha mining, a Mineshaft corpse announcement to party chat, Corpse highlight (depth-tested), Metal Detector solver.
- **Fishing:** Fishing QoL, sea creature alerts, rare drop messages, a Bait HUD and low-bait alert, HotSpot waypoints, hiding other players' bobbers.
- **Foraging:** Foraging QoL, Beacon solver.
- **Safari and Hunting:** a Mob Finder (depth-tested boxes), a shard checklist, floor drop highlight, Hideon highlight, a Lasso display, Hunting box value.
- **Slayer:** depth-tested hitboxes for your boss and minibosses, Slayers QoL.
- **Dungeons:** Dungeon QoL, Requeue, dungeon titles, positional messages.
- **Kuudra:** Kuudra QoL, Requeue, and a **Desert** texture theme for the Kuudra arena (purely visual).
- **Inventory:** active pet highlight, item rarity, inventory search, price tooltip, enchant colors, enchant book labels, sack display.
- **Misc:** GUI options, auto-updates, cosmetics, sounds, chat tools (including an event message hider), Chat Commands, Experimentation Table solver, Trapper solver, Carrot Candy display, a Ubik's Cube helper, hide nametags through walls, a deployable HUD.
- **Profit Trackers:** Pests, Fishing, Crystal Nucleus, Slayers, Experiments, Dungeons, Kuudra, Corpses. Protections stop items from sacks, crafting, stashes and menus from being counted as drops.
- **Custom Highlight:** your own rules that highlight mobs by name or type (depth-tested).
- **Custom Chat Notify:** a title or sound when a chat message matches your text.
- **CommandKeybinds:** run any command with a key, optionally only on chosen islands.
- **Ordered Waypoints:** waypoint routes with groups and import/export. Lines and boxes can be shown through walls (waypoints only).
