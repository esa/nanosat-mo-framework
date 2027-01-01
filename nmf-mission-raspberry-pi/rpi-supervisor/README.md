NanoSat MO Supervisor: Raspberry Pi
============

The NanoSat MO Supervisor of the Raspberry Pi mission. It extends the generic NanoSat MO Supervisor of the NMF Core, so most of its behaviour comes from there.

It provides the Platform services of `rpi-platform-impl`.
Two of them are available:
* The GPS service, which takes the position from the lite simulator (`nmf-mission-simulator-lite`).
* The Camera service, which returns a single stored image (`CameraSingleImageAdapter`).
  There is also an adapter for a USB webcam (`CameraRaspberryPiAdapter`), which is not used by default.

Like every Supervisor, it has the default Monitor and Control set, which includes the version of the operating system (`os.version`) and an action to set the system clock.
Its Monitor and Control adapter (`MCRaspberryPiAdapter`) adds the following Parameters:
* System.CurrentPartition: the partition that the operating system runs from.
* App.Geofence: the geofences that start or stop Apps depending on the position of the spacecraft. Setting it adds or removes a geofence, for example `ADD:app1:40.123456:50.123456:100.5:true`.

And the following Actions:
* System.Reboot: reboots the Raspberry Pi.
* GPS_Sentence: accepted, but does nothing on this platform.
