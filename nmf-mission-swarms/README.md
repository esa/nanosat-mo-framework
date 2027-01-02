# NanoSat MO Framework - Mission: Swarms

This project provides the tools to simulate and manage a constellation of NMF satellites on one computer.
Each satellite runs in a container, with its own Supervisor, orbit, node number and IP address.

| Module | Description |
| --- | --- |
| [constellation-management-tool](constellation-management-tool) | Constellation Management Tool (CMT): creates, monitors and removes the simulated satellites. It has a command line and a graphical interface. |
| [swarms-proxy](swarms-proxy) | Directory service for the constellation, and a Ground MO Proxy for a single spacecraft over Space Packets (MAL-SPP). |

## Features

- Creation of multiple satellites, with a common orbit or with an individual orbit for each satellite.
- Fixed IP addresses: node *n* has the address `172.28.0.n` (nodes 1 to 255).
- A Directory service that lists the Supervisors of all satellites.
- Connection to satellites that are already running (graphical interface only).
- Management of NMF Packages and Apps on multiple satellites (graphical interface only, see [Limitations](#limitations)).

## Building

Docker is required.
Run the following commands from the root of the repository:

```bash
# Build the NMF, including the Constellation Management Tool
mvn install

# Build the Docker images of the lite simulator and of the constellation Directory service
mvn install -Pdocker -pl nmf-mission-simulator-lite/lite-space-filesystem,nmf-mission-swarms/swarms-proxy
```

The following satellite images are available:

| Image | Module | Platform services |
| --- | --- | --- |
| `lite` (default) | `nmf-mission-simulator-lite/lite-space-filesystem` | GPS |
| `orekit` | `nmf-mission-simulator-orekit/sim-orekit-space-filesystem` | GPS, Camera, ADCS and other simulated payloads |
| `barebone` | `nmf-mission-barebone/barebone-space-filesystem` | None |

## Starting a constellation

```bash
cd nmf-mission-swarms/constellation-management-tool
./runCMT.sh --nodes 2
```

The tool prints the Directory service URI of each satellite and of the constellation:

```
node 1    nmfsim-constellation-1       172.28.0.1       maltcp://172.28.0.1:1024/nanosat-mo-supervisor-Directory
node 2    nmfsim-constellation-2       172.28.0.2       maltcp://172.28.0.2:1024/nanosat-mo-supervisor-Directory
...
INFO: Directory URI: maltcp://172.28.255.253:1024/constellation-directory-Directory
```

Press Ctrl+C to stop the constellation and remove its containers.
Only one constellation can run at a time.

To define the orbit of each satellite, create a CSV file with the Keplerian elements, for example `orbits.csv`:

```
# name;A[km];E;i[deg];RAAN[deg];ARG_PER[deg];TRUE_A[deg]
leader;7021.0;0.0;98.05;340.0;0.0;0.0
follower;7021.0;0.0;98.05;340.0;0.0;15.0
```

```bash
./runCMT.sh --csv orbits.csv
```

| Option | Description |
| --- | --- |
| `--nodes <count>` | Number of satellites. All satellites have the same orbit. |
| `--csv <file>` | CSV file with the name and the orbit of each satellite. |
| `--name <name>` | Name of the constellation. The containers are named `nmfsim-<name>-<node>`. Only with `--nodes`. |
| `--image <image>` | Satellite image: `lite`, `orekit` or `barebone`. |
| `--help` | Lists all options. |

Without options, `./runCMT.sh` opens the graphical interface.
To read the log of a satellite, use `docker logs <container name>`.

See also the [documentation of the Constellation Management Tool](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#tooling/constellation).

## Running an App on a satellite

The satellite images do not include Apps.
The following example installs and runs the `hello-world` App on node 1 with the [CLI](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#tooling/cli).
Run it from the root of the repository, while a constellation with the `lite` image is running:

```bash
PACKAGE=hello-world-6.1-SNAPSHOT.nmfpack
FILE=sdk/examples-apps/hello-world-simple/target/$PACKAGE
SECRET=nmf-mission-simulator-lite/lite-space-filesystem/target/space-filesystem/nanosat-mo-framework/bootloader/supervisor-secret.credential
CLI=sdk/sdk-playground-environment/run_CLI.sh
SAT1=maltcp://172.28.0.1:1024/nanosat-mo-supervisor-Directory

docker cp $FILE nmfsim-constellation-1:/nanosat-mo-framework/packages/
$CLI software-management install $PACKAGE --sha256 $(sha256sum $FILE | cut -d' ' -f1) -r $SAT1 --credential-file $SECRET
$CLI apps-launcher run hello-world -r $SAT1 --credential-file $SECRET
$CLI parameter list -r $SAT1 -p hello-world
```

The credential file is generated when the image is built.
All satellites that use the same image have the same credential.

## Limitations

- The satellite images use the access control mode `enforce`, and the CMT does not support credentials.
  The Supervisors reject the requests of the App Manager and the Package Manager of the CMT.
  To use these functions in a simulation, build the satellite image with
  `-Dgenerate-filesystem.accessControl=audit -Dgenerate-filesystem.requirePackageChecksum=false`.
- In `enforce` mode, the CLI must connect to the Directory service of the satellite.
  The Directory service of the constellation cannot be used, because the CLI sends the credential only to the address given with `-r`.
- All satellites and the ground are on the same Docker network.
  Contact windows, link delay, limited bandwidth and multi-hop routing are not simulated.
- The domain of an App does not include the node number.
  Two instances of the same App on different satellites have the same domain.
- The option `--container-tool kubernetes` is not implemented.

## Future scenarios: inter-satellite links

An inter-satellite link (ISL) is a direct communication link between two satellites.
The following scenarios are planned:

| # | Scenario | Description | Example |
| --- | --- | --- | --- |
| 1 | App to App | An App uses the services of an App on another satellite. | An App on satellite 2 receives the cloud detection results of an App on satellite 1. |
| 2 | Multi-hop | Ground communicates with a satellite through one or more other satellites. | Ground starts an App on satellite 3 through satellites 1 and 2. |
| 3 | App to remote Supervisor | An App uses the services of the Supervisor of another satellite. | An App on satellite 1 detects a ship and requests a picture from the camera of satellite 2. |
| 4 | One to many | A satellite exchanges data with a group of satellites. | Each satellite publishes its position to the other satellites of the swarm. |
| 5 | Bulk data transfer | Large files are transferred between satellites. | Ground uploads an NMF Package to satellite 1, which distributes it to the other satellites. |

Each scenario must support permanent links and links that are available only during contact windows.
Scenarios 1, 3, 4 and 5 must also support multi-hop paths.

The current support and the missing functions are:

| # | Current support | Missing functions |
| --- | --- | --- |
| 1 | Supported if the Directory service URI of the other satellite is known. | Discovery of satellites, and recovery after a link interruption. |
| 2 | Not supported. | Simulation of separate links, and routing between satellites. |
| 3 | Supported in the access control modes `audit` and `off`. Rejected in `enforce` mode. | Permissions for Apps of other satellites. |
| 4 | Partially supported: an App can connect to each satellite individually. | Group communication, and management of the satellites in a group. |
| 5 | Not supported. | File transfer with resume and priority. |

See also [App ISL](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#development-app/inter-satellite-link).
