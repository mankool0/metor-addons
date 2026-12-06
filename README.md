# mankool's Meteor Addons

A collection of custom addons for Meteor Client (Minecraft 1.21.11).

## Modules

### HighwayFly
Flies you along the nether highways to a destination. Stand on a highway in the nether wearing an elytra, pick whose
highways to fly in `server`, set `x` and `z` (nether coordinates, or overworld ones with `coordinates` set to
Overworld), and turn the module on. It takes off, flies the cheapest way along the highways to the point of the network
nearest your destination, and lands there. It says how far that is and about how long it takes ("About 3 minutes",
"About 1 hour 25 minutes").

- The elytra takes no durability damage: the glide is stopped and restarted with every movement packet, so it never
  runs the second of unbroken gliding that costs a point of durability. This is always on, with nothing to set.
- Turns at junctions, slows down only where something is actually in the way ahead, and squeezes lower or to one
  side to get through a tight tunnel. A stretch it cannot pass is closed and the route goes round it.
- Takes off again if the server pulls you down, and waits for chunks to load before flying into them.
- Kicked or dropped mid-flight, it stays on and flies on once you are back on the same server, by auto-reconnect or
  by hand. Leaving through the menu ends the flight.
- Your view turns to face down the road while it flies; Meteor's Freelook lets you look around.
- `speed` is in blocks a tick: 3 is 60 blocks a second.
- Elytra-fly is turned off while it flies.
- `disconnect-on-arrival` leaves the server once landed at the end of the route, and turns auto-reconnect off.
- `disconnect-on-early-stop` leaves the server, and turns auto-reconnect off, when a flight under way ends short of the
  destination: blocked with no way round, no floor to land on, no take-off, or pulled down again and again. Turning the
  module off yourself stays connected.

The highways are built into the addon, from a snapshot of the public highway map: the roads, and which stretches of
them are dug through, narrow, or unfinished.

## Installation

1. Download the jar from the [Releases](https://github.com/mankool0/metor-addons/releases) page: every branch has a
   dev build, rebuilt on each push (this one is `snapshot-highway-flight`)
2. Place the JAR file in your `.minecraft/mods` folder alongside Meteor Client
3. Launch Minecraft

## Building from Source

```bash
git clone https://github.com/mankool0/metor-addons
cd metor-addons
./gradlew build
```

`./gradlew test` checks the route planner against the built-in network. The build needs Java 25 to run Gradle; the
addon itself runs on the Java 21 Minecraft uses.
