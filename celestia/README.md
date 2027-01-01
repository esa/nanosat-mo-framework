## NanoSat MO Framework - Mission - Simulator - Celestia

This project shows the simulated spacecraft in [Celestia], a 3D viewer of space.
It works with the Orekit simulator, which the playground environment runs, and with the lite simulator.

It contains an add-on for Celestia, with the model of the spacecraft and the Lua script that moves it,
and the definition of a container that runs Celestia.

### Requirements

- Docker. Celestia runs in a container, so it does not have to be installed.
- A desktop with an X display.
- `xhost`, which `run.sh` uses to give the container access to the display.
  In Ubuntu, it is part of the `x11-xserver-utils` package.

Celestia uses the graphics card of the host if `/dev/dri` exists.
Otherwise, it renders in software.

### Running

From `sdk/sdk-playground-environment`, start the Supervisor with the simulator, and then Celestia in another terminal:

```
./run_Supervisor.sh
./run_Celestia.sh
```

The first start of Celestia builds the container image, which takes a few minutes.

The two can be started in any order, and each of them can be restarted while the other one runs.
The simulator tries to connect to Celestia every 3 seconds.

`run_Celestia.sh` calls the `run.sh` script of this directory, which can also be used directly:

```
./run.sh                # build the image if it does not exist, and start Celestia
./run.sh --fullscreen   # start Celestia in full screen
./run.sh --rebuild      # build the image again, and start Celestia
```

All other options are passed on to Celestia, and must come after the options of `run.sh`.

Celestia saves its settings, including the size of its window, in `~/.local/share/nmf-celestia`.

### Configuration

The Orekit simulator connects to Celestia by default.
Its settings are in the file `_SIMULATOR-header.txt`, in the working directory of the Supervisor.
The simulator creates this file at its first start, with these values:

```
celestia=true
celestiaHost=127.0.0.1
celestiaPort=5909
```

- `celestia` turns the connection on or off.
- `celestiaHost` is the machine that Celestia runs on.
  The container uses the network of its host, so `127.0.0.1` is correct if the simulator runs on the same machine.
  The environment variable `CELESTIA_HOST` of the Supervisor has priority over this setting.
- `celestiaPort` is the port that Celestia listens on.
  Celestia always uses port 5909, on all network interfaces.
  This number is set in `orbitattitude-realtime.lua` (`PORT`).

In the playground environment, the file is in
`sdk/sdk-playground-environment/target/space-filesystem/nanosat-mo-framework/`, so a clean build deletes it.
The default values are defined in the `SimulatorHeader` class.

The environment variable `SPACECRAFT_NAME` of the Supervisor sets the name that Celestia shows.
The default is `cubesat`.

The lite simulator does not connect by default.
Its settings are described in its [README](../nmf-mission-simulator-lite/README.md).

### What Celestia shows

- The spacecraft on its orbit, with its current attitude.
  It is drawn about 210 km wide, because it would not be visible at its real size.
  The lite simulator does not send an attitude, so its spacecraft has a fixed orientation.
- Arrows on the first spacecraft: the X axis (red), the Y axis (green), the Z axis (blue),
  and the directions to the Earth (cyan), the Sun (yellow) and the Moon (grey).
- The name and the attitude mode of each spacecraft, and the time of its latest position, as text in the window.

Up to four simulators can be connected at the same time.
Their spacecraft are called `cubesat-1` to `cubesat-4` in Celestia.
To tell them apart, start each Supervisor with a different `SPACECRAFT_NAME`.
A simulator that connects again gets the same spacecraft as before, if it is still free.
A fifth simulator is refused, and tries again every 3 seconds.

The ground stations in `extras/stations/` are hidden.
To show the coverage of a station, set the first `Visible` entry in its file to `true`.

### How it works

Celestia is the server and the simulator is the client, so several simulators can connect to the same Celestia.

```
CelestiaIf (Orekit simulator) or CelestiaFeeder (lite simulator)
      │
      │  time, position, velocity and attitude, 10 times per second (TCP, port 5909)
      ▼
orbitattitude-realtime.lua (Lua script in Celestia)
      │
      │  position and attitude, for every frame
      ▼
cubesat.ssc (definition of the spacecraft in Celestia)
```

The protocol consists of lines of text:

1. The simulator connects and sends `connection_successful <name of the spacecraft>`.
   Celestia answers with `connection_alive`.
2. The simulator sends a sample, and Celestia answers with `connection_alive`.
   The simulator waits for this answer before it sends the next sample.
   It always sends the newest sample, and skips the older ones.
3. Either side can close the connection at any time.
   Both sides also accept the line `connection_stop`, which ends the connection.

A sample is one line with four lists, which have one entry per parameter:

```
$DATA_START$ $PROTOCOL_VERSION_1.1$ <ids> // <names> // <values> // <units> $DATA_END$
```

The Lua script reads these parameters and ignores the others:

| Parameter | Description |
|---|---|
| `SIM_EPOCH_TIME` | Time of the sample in UTC, for example `2027-01-01T11:56:15.671Z` |
| `X_ICF`, `Y_ICF`, `Z_ICF` | Position in km, from the centre of the Earth, in the J2000 equatorial frame |
| `VX_ICF`, `VY_ICF`, `VZ_ICF` | Velocity in km/s, in the same frame |
| `QS_ICF`, `QX_ICF`, `QY_ICF`, `QZ_ICF` | Attitude as a quaternion, with the scalar part first |
| `INFO` | The text after the last <code>&#124;</code> is the attitude mode |

The script draws the spacecraft between two samples, about one second behind the newest one.
The movement is therefore smooth, even if a sample arrives late.
The script never waits for data: if no simulator is connected, the spacecraft stays at its last position.

### Files

| File | Description |
|---|---|
| `Dockerfile` | Defines the container image |
| `run.sh` | Builds the image if needed, and runs it with the display, the graphics card and the network of the host |
| `entrypoint.sh` | Creates the configuration of Celestia and starts Celestia, inside the container |
| `startup.celx` | Runs when Celestia starts: points the camera at the spacecraft, with north at the top of the image, hides the orbit lines, and sets the clock |
| `luahook.lua` | Adds the directories of the add-on and of LuaSocket to the search path for Lua modules |
| `module-shim.lua` | Loads `orbitattitude-realtime.lua` from the add-on, see [Development](#development) |
| `extras/cubesat/` | Add-on with the spacecraft: its definition (`cubesat.ssc`), its 3D models and the Lua script |
| `extras/cubesat/celxx/orbitattitude-realtime.lua` | Receives the samples, and calculates the position and the attitude for Celestia |
| `extras/stations/` | Ground stations, and the 3D models of their coverage |
| `tools/stub-simulator.py` | Replaces the simulator in tests |
| `tools/tap-simulator.py` | Replaces Celestia in tests |

### Container image

The image is based on Ubuntu 22.04 and contains Celestia 1.6.4 and LuaSocket.

The add-on does not work with the packages of Celestia 1.7.
They ignore the `ScriptedOrbit` and `ScriptedRotation` entries of `cubesat.ssc`, and do not load the Lua script.
Celestia 1.6.4 is not in the Ubuntu archive: it is installed from [celestiaproject.space][Celestia],
which provides it for Ubuntu 22.04 and older.

The spacecraft that Celestia shows around the Earth by default are removed, except the International Space Station.

#### Textures of the Earth

The textures that come with Celestia have a low resolution.
The build of the image replaces them with these files, which it downloads:

| Texture | Size in pixels | Source |
|---|---|---|
| Day side | 5400 x 2700 | NASA Earth Observatory, *Blue Marble: Next Generation* |
| Night side | 13500 x 6750 | NASA Earth Observatory, *Earth at Night* |
| Clouds | 8192 x 4096 | Add-on by John van Vliet, published on the Celestia Motherlode and made from the NASA Blue Marble image `cloud_combined_8192.tif` |

NASA material is not subject to copyright, but NASA asks to be named as the source.
John van Vliet does not state any licence terms for the add-on.

The build fails if a download fails, or if a file is smaller than expected or has the wrong format.

To use another image for the day side or the night side, set the build argument `NASA_EARTH_DAY` or `NASA_EARTH_NIGHT`
to the URL of a JPEG file:

```
docker build -t nmf/celestia --build-arg NASA_EARTH_DAY=<URL> .
```

- The file must have at least 2 MB for the day side, and 5 MB for the night side.
- The image must not be larger than the `GL_MAX_TEXTURE_SIZE` of the graphics card, for example 16384 pixels.
  The largest day map of NASA is 21600 pixels wide, and is not used for this reason.

The cloud add-on sets the speed of the clouds (`CloudSpeed`) to 0.
At the default speed of Celestia, which is 65, clouds with this resolution appear as white stripes.

### Development

`run.sh` mounts `extras/`, `startup.celx`, `luahook.lua` and `module-shim.lua` into the container.
Changes to these files take effect at the next start of Celestia.
Changes to `Dockerfile` and `entrypoint.sh` need `./run.sh --rebuild`.

To test Celestia without a simulator, run `./tools/stub-simulator.py`.
It sends the positions of a circular orbit, and prints the number of messages and the last answer of Celestia.
By default, one orbit takes 90 seconds (`--period`), and there are 0.5 seconds between two messages (`--interval`).

To test a simulator without Celestia, run `./tools/tap-simulator.py`, which prints the attitude each time it changes.
Celestia must not run at the same time, because both use port 5909.

Notes about Celestia 1.6:

- Errors that occur while Celestia loads the add-on are written to its debug console, and not to the terminal.
  The `~` key opens the console, and the Up and Down keys scroll it.
  Open it soon after the start, because the messages about textures replace the older ones.
  Syntax errors in `orbitattitude-realtime.lua` are an exception: `module-shim.lua` prints them in the terminal.
- Errors that occur while the Lua script runs are not reported.
  To find them, print messages with `io.write()` and `io.flush()`, which appear in the terminal.
- `ScriptedOrbit` calls the method `position`, and `ScriptedRotation` calls the method `orientation`.
  If the method does not exist, there is no error message, and the spacecraft stays at the centre of the Earth.
- Lua modules are loaded from `/usr/share/celestia` and its subdirectory `celxx`, and not from the add-on.
  For this reason, `module-shim.lua` is placed there, and loads the script from the add-on.
- In `startup.celx`, the Y axis points to the north pole of the ecliptic, and not to the north pole of the Earth.
  The direction of the north pole of the Earth is `(0, cos 23.4392911°, -sin 23.4392911°)`, and is used as the top of the image.
  The line of sight is kept at least 25° away from the axis of the Earth,
  because there is no north direction in the image if the camera looks along this axis.

### Known limitations

- The violet arrow on the first spacecraft should show the velocity, but it points in a wrong direction.
  The Lua function that it needs, `RealTimePropOrbit`, does not exist.
- `run.sh` gives all local users access to the X display (`xhost +local:`), and this access remains after Celestia ends.
  To remove it, run `xhost -local:`.
- `darmstadt.ssc` shows the coverage of the Kiruna station, because there is no 3D model for Darmstadt.
- The axes of the ground stations cannot be shown, because their 3D models are missing
  (`x-vector.3ds`, `y-vector.3ds` and `z-vector.3ds`).

### Source Code

The source code of the NanoSat MO Framework can be found on [GitHub].

### Bugs Reporting

Bug Reports can be submitted on: [Issues]


## License

The NanoSat MO Framework is **licensed** under the **[European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4]**.

[![][ESAImage]][website]

[ESAImage]: http://www.esa.int/esalogo/images/logotype/img_colorlogo_darkblue.gif
[European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4]: https://github.com/esa/nanosat-mo-framework/blob/master/LICENCE.md
[GitHub]: https://github.com/esa
[Issues]: https://gitlab.com/esa/NMF/nmf-issues/-/issues
[website]: http://www.esa.int/
[NanoSat MO Framework]: https://nanosat-mo-framework.github.io/
[Celestia]: https://celestiaproject.space/
