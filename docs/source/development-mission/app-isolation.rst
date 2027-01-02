===============
App Isolation
===============

.. contents:: Table of contents
   :local:

The NMF Supervisor can launch each NMF App under one of several isolation strategies. The chosen strategy is
set once per mission deployment and applies to every app managed by that Supervisor.

Overview
--------

.. list-table::
   :header-rows: 1
   :widths: 18 20 18 18 26

   * - Mode
     - Filesystem isolation
     - Process isolation
     - Extra dependencies
     - Use cases
   * - ``none``
     - No
     - No
     - None
     - Development and the SDK simulator
   * - ``linux-userspace``
     - Yes (per-user)
     - No
     - ``sudo``, ``adduser``
     - OBC images that cannot take extra packages
   * - ``bubblewrap``
     - Yes (read-only host)
     - Yes (namespaces)
     - ``bwrap``
     - OBCs where ``bwrap`` can be installed
   * - ``docker-containers``
     - Yes (container)
     - Yes (container)
     - Docker daemon
     - Missions already running Docker, or apps needing different Java versions

How isolation is configured
----------------------------

The isolation mode is selected via the ``appsIsolation`` parameter of the ``nmf-linux-maven-plugin``. The
plugin bakes the chosen value into the Supervisor startup script as the JVM system property
``esa.mo.nmf.packagemanager.appsIsolation``. The Supervisor reads this property at startup and selects the
corresponding ``AppsLauncherManager`` implementation.

Add the parameter inside the plugin's ``<configuration>`` block in the mission filesystem module (see
:doc:`filesystem`):

.. code-block:: xml

    <configuration>
      <supervisorMainClass>esa.mo.nmf.mission.example.MySupervisor</supervisorMainClass>
      <appsIsolation>linux-userspace</appsIsolation>
    </configuration>

If ``appsIsolation`` is omitted the default value is ``none``.

The plugin writes the mode as ``apps-isolation`` in ``bootloader/config.properties``,
which the startup script reads at every boot.
The Boot Report states the mode on its ``INITIALISATION security`` line, with the other security settings.
If the value in that file is not one of the four modes, or the file has no such value,
the Supervisor still starts but runs no App:
``runApp`` fails with the ``Internal`` error, whose reason names the value,
and the Boot Report has an ``INITIALISATION FAIL apps-isolation`` line.
An unknown value is never taken for ``none``.

.. note::

   The isolation mode applies on Linux. When the Supervisor runs on Windows it always uses the Windows app
   launcher, whatever ``appsIsolation`` is set to.

When the Supervisor ends
------------------------

The apps that the Supervisor started end with it, in every isolation mode, even when it is killed.
A clean shutdown stops them, but a Supervisor that is killed or crashes runs no shutdown code.
Linux does not end the processes of a parent that dies, so these apps would keep running.
No Supervisor would know of them, and the next one could not start them again while they hold their lock.

So the Supervisor starts each app with a pipe as its standard input and never writes to it.
When the Supervisor's process ends, however it ends, the kernel closes the pipe.
The app then reads the end of its standard input and closes itself.
The Supervisor sets the ``esa.mo.nmf.endWithSupervisor`` system property for the apps it starts.
An app started in any other way, such as from a terminal or an IDE, does not watch its standard input.
Under ``docker-containers`` the container is run with ``-i``, so that the app has the pipe as its standard input.

Isolation mode: none
--------------------

All NMF Apps run as the same OS user that launched the Supervisor. No additional OS-level separation is
applied.

This is the default and is appropriate for development and for running the SDK simulator. It is not
recommended for a production spacecraft because a misbehaving or compromised app can read and write the files
of every other app.

Isolation mode: linux-userspace
-------------------------------

Each NMF App runs under a dedicated Linux user account. The account is created automatically by the Package
Management service when the ``*.nmfpack`` file is installed; the username is derived from the app name.

The Supervisor launches each app via ``sudo nmf-app-run <appuser> <start-command>``, which gives each app a
separate home directory and file-permission boundary enforced by the OS kernel.

**Requirements:**

- The Supervisor user, ``nmf-admin``, may run only three commands as root, through ``sudo``:
  the root-owned helper ``/usr/local/sbin/nmf-app-run``, which runs a command as the user of an app, to start it,
  the root-owned helper ``/usr/local/sbin/nmf-app-account``, which creates and deletes the account of an app
  and gives the app's own directories to its group,
  and the root-owned helper ``/usr/local/sbin/nmf-set-clock``, which shifts the clock by a delta
  (see :ref:`setting-the-clock`).
  The run helper refuses any user that is not an app's, and any option;
  the account helper refuses any account that is not an app's and any other directory;
  the clock helper refuses anything but an integer number of milliseconds.
  The account helper does not go through the files in the directories of an app as root,
  because the app or the Supervisor can replace them with links at any time.
  It gives only the installation directory itself to the app's group, which keeps the other apps out.
  The installed files in it are readable for everybody who can enter the directory.
  When an app is uninstalled without keeping its data, the helper also ends all processes of its user.
  Generic commands such as ``su``, ``adduser``, ``chgrp`` or ``chmod`` must not be allowed,
  because they accept any argument and would make the Supervisor equivalent to root.
  ``setup_linux_userspace.sh`` installs the helpers and writes these rules to ``/etc/sudoers.d/nmf-admin``.
  An update of the NMF does not replace them, because they belong to root.
  On a host that was set up for NMF 6.0, the Supervisor starts the apps with ``su`` until they are replaced:
  see NMF-2026-020 in the security advisories.
- The ``nmf-admin`` account has no password and is locked, so nobody can log in as it.
  It is started by root, for example from a service unit.
  Operators who need a shell as ``nmf-admin`` use their own account and ``sudo -iu nmf-admin``.
- The OS must have ``sudo`` and ``su`` available (standard on any full Linux distribution).

This mode is the recommended choice for production missions on Linux hardware. It provides strong per-app
filesystem isolation with no additional runtime dependencies beyond a standard Linux userland.

Isolation mode: bubblewrap
--------------------------

Each NMF App runs inside a bubblewrap (``bwrap``) sandbox. The sandbox configuration applied by the NMF is:

- Only what the App needs is mounted.
  Every App runs as the Supervisor's user, so anything else that was mounted could be read by the App.
- The system directories (``/usr``, ``/etc``, ``/bin``, ``/sbin`` and the ``/lib`` directories)
  and the Supervisor's Java runtime are mounted read-only.
- From the NMF, only ``jars-nmf``, ``jars-shared-libraries`` and ``java`` are mounted read-only,
  as the App's start script uses them.
- The App's working directory, its log directory and its storage are mounted read-write.
- The other Apps, the logs, the packages, the receipts, the ``bootloader`` directory and the Supervisor's home are not mounted.
- ``/proc`` belongs to the sandbox, so the App sees only its own processes;
  ``/dev`` holds only the standard devices, and ``/tmp`` is a private ``tmpfs``.
- All Linux namespaces except the network namespace are unshared (``--unshare-all --share-net``).
- The sandbox has no capabilities and cannot gain any (``no_new_privs``).
- The sandbox inherits only ``JAVA_OPTS`` and a minimal ``PATH`` from the Supervisor; all other environment
  variables are cleared.
- The ``PATH`` is the bin directory of the Supervisor's Java runtime, then ``/usr/local/bin:/usr/bin:/bin``,
  so that the app finds ``java`` where it is not in the system directories, as in the ``eclipse-temurin`` images.
  The ``esa.mo.nmf.packagemanager.bubblewrap.path`` property replaces it.
- The sandbox is also linked to the Supervisor via ``--die-with-parent``: if the Supervisor is killed the
  sandboxed app is killed with it.

The NMF root must not be inside one of the system directories, or it would be mounted with them.

The NMF applies no seccomp filter to the sandbox.
A mission that needs one, or an AppArmor or SELinux profile, sets it up on the host,
for example by confining the Supervisor and the processes that it starts.

**Requirements:**

- ``/usr/bin/bwrap`` must be present and executable on the OBC. On Debian/Ubuntu: ``apt-get install
  bubblewrap``.
- The Supervisor user must have permission to execute ``bwrap``. On kernels with user-namespace support this
  is typically available without any special privilege.
- Ubuntu 23.10 and later restrict, by default, the unprivileged user namespaces that ``bwrap`` creates
  (``kernel.apparmor_restrict_unprivileged_userns=1``).
  ``bwrap`` then fails, for example with ``bwrap: setting up uid map: Permission denied``,
  and no app starts.
  The narrowest way out is an AppArmor profile that lets only ``bwrap`` create user namespaces,
  saved as ``/etc/apparmor.d/bwrap`` and loaded with ``sudo apparmor_parser -r /etc/apparmor.d/bwrap``:

  .. code-block:: text

      abi <abi/4.0>,
      include <tunables/global>

      profile bwrap /usr/bin/bwrap flags=(unconfined) {
        userns,
        include if exists <local/bwrap>
      }

  Setting ``kernel.apparmor_restrict_unprivileged_userns=0`` also works,
  but it lifts the restriction for every program on the host, not only for ``bwrap``.

Bubblewrap restricts what each App can see, its namespaces and its capabilities,
but every App runs as the same user, the Supervisor's.
Under ``linux-userspace``, each App runs as its own user instead.
The trade-off is the dependency on ``bwrap`` being available on the target hardware.

Isolation mode: docker-containers
---------------------------------

Each NMF App runs inside its own Docker container, started by the Supervisor with ``docker run``. The
container configuration applied by the NMF is:

- The container is named ``nmf-app-<appname>`` and is removed once the app exits (``--rm``).
- The container runs as the Supervisor's own user (``--user``), never as root.
- Only what the app needs is bind-mounted, at the same absolute path, so its start script resolves it:
  the ``jars-nmf``, ``jars-shared-libraries`` and ``java`` directories of the NMF read-only,
  and the app's own directory, its logs and its storage read-write.
  The rest of the NMF root is not mounted, so the app cannot change the Supervisor's software or the other apps.
- The container drops every Linux capability and cannot gain any (``--cap-drop ALL``, ``--security-opt no-new-privileges``).
- The number of processes, the memory and the processor time are capped (see the configuration below).
- The container joins the Docker network configured below (``host`` by default) so that the app can reach the
  Supervisor's Directory service.
- The Directory service URI is passed into the container through ``JAVA_OPTS``.
- Stopping an app stops its container, rather than signalling a process.

The NMF root must not be inside one of the system directories, so that the app's bind mounts do not expose it.

**Configuration:**

- ``esa.mo.nmf.packagemanager.docker.image`` — the image the apps run in. Defaults to
  ``eclipse-temurin:21-jre``. It must provide a JRE the apps can run on and a POSIX shell.
- ``esa.mo.nmf.packagemanager.docker.network`` — the Docker network the containers join. Defaults to
  ``host``.
- ``esa.mo.nmf.packagemanager.docker.pidsLimit`` — the most processes a container may run. Defaults to
  ``512``; ``0`` turns the cap off.
- ``esa.mo.nmf.packagemanager.docker.memory`` — the container memory limit, a Docker value such as
  ``512m``. By default the app's maximum heap plus 256 MB; an empty value turns the cap off.
- ``esa.mo.nmf.packagemanager.docker.cpus`` — the processor limit, a Docker ``--cpus`` value such as
  ``1.5``. Off by default.

**Requirements:**

- The ``docker`` command must be on the Supervisor's ``PATH``.
- The Supervisor user must be allowed to talk to the Docker daemon, which usually means membership of the
  ``docker`` group. Note that this is equivalent to root on the host, so it weakens the boundary between the
  Supervisor and the OS even as it strengthens the one between the apps.
- When the Supervisor itself runs in a container, it starts the app containers through the Docker daemon of
  the host, beside its own container rather than inside it.
  The daemon then looks up every mounted path on the host,
  so the NMF root and the Supervisor's home directory must be bind-mounted into the Supervisor's container
  from the host, at the same paths.
  The Supervisor's container also needs the ``docker`` client and the socket of the daemon
  (``/var/run/docker.sock``).
  A filesystem copied into the Supervisor's image is not on the host,
  and every app then fails to start with the Docker error
  ``mounts denied: The path ... is not shared from the host and is not known to Docker``.

Docker containers isolate the filesystem and the process tree, pin the runtime that each app sees, and cap the
resources each app may use, which the other modes do not. The trade-offs are the Docker daemon as a runtime
dependency and the privilege that access to it carries.
