# Celestia in a container, for the add-on in extras/. See README.md.

# Celestia 1.6.4, because the packages of 1.7 ignore the ScriptedOrbit and
# ScriptedRotation entries of cubesat.ssc. The packages of 1.6.4 exist for
# Ubuntu 22.04 (jammy) and older.
FROM ubuntu:22.04

ARG CELESTIA_SUITE=jammy
ARG CELESTIA_REPO=https://celestiaproject.space/ubuntu

RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl gnupg \
 && curl -fsSL -o /usr/share/keyrings/celestiaproject.asc \
      https://celestiaproject.space/celestiaproject.key \
 && echo "deb [signed-by=/usr/share/keyrings/celestiaproject.asc] ${CELESTIA_REPO}/ ${CELESTIA_SUITE} main" \
      > /etc/apt/sources.list.d/celestia.list \
 && apt-get update \
 && apt-get install -y --no-install-recommends \
      celestia \
      celestia-common \
      libgl1-mesa-dri \
      fonts-dejavu-core \
      tzdata \
      lua-socket \
      unzip \
 && rm -rf /var/lib/apt/lists/*

# Removes the spacecraft that Celestia shows around the Earth by default, except the
# International Space Station.
RUN rm -f /usr/share/celestia/extras/shroxclassic.ssc \
          /usr/share/celestia/extras/skylab.ssc \
 && rm -rf /usr/share/celestia/extras-standard/hubble \
           /usr/share/celestia/extras-standard/mir \
 && test -d /usr/share/celestia/extras-standard/iss \
      || { echo "FAILED: the Space Station was meant to be kept" >&2; exit 1; }

# LuaSocket is in the directories of Lua 5.1, which Celestia does not search by
# default. The ";;" stands for the default path.
ENV LUA_PATH="/usr/share/lua/5.1/?.lua;/usr/share/lua/5.1/?/init.lua;;"
ENV LUA_CPATH="/usr/lib/x86_64-linux-gnu/lua/5.1/?.so;;"

# Celestia saves its settings in the home directory. run.sh mounts a directory of the
# host there.
ENV HOME=/home/celestia

# run.sh starts the container with the ID of the current user, which is not known
# here. For this reason, all users can write into the home directory.
RUN mkdir -p ${HOME}/.local/share/celestia/extras \
 && chmod -R 777 ${HOME}

# For startup.celx and luahook.lua, which run.sh mounts. They are not mounted into the
# home directory, because Docker would create empty files in the directory of the host.
RUN mkdir -p /opt/nmf && chmod 755 /opt/nmf

WORKDIR ${HOME}

COPY entrypoint.sh /usr/local/bin/celestia-entrypoint
RUN chmod +x /usr/local/bin/celestia-entrypoint

# Textures of the Earth with a higher resolution than the ones of Celestia.
#
# Source: NASA Earth Observatory, Blue Marble: Next Generation (day side) and Earth at
# Night (night side). NASA material is not subject to copyright, but NASA asks to be
# named as the source.
#
# The images must not be larger than the GL_MAX_TEXTURE_SIZE of the graphics card, for
# example 16384 pixels.
#
# The build fails if a download fails, if a file is too small, or if it is no JPEG file.
ARG NASA_EARTH_DAY=https://eoimages.gsfc.nasa.gov/images/imagerecords/73000/73909/world.topo.bathy.200412.3x5400x2700.jpg
ARG NASA_EARTH_NIGHT=https://eoimages.gsfc.nasa.gov/images/imagerecords/79000/79765/dnb_land_ocean_ice.2012.13500x6750.jpg

RUN set -eu; \
    fetch() { \
        url="$1"; out="$2"; least="$3"; \
        curl --fail --location --silent --show-error --retry 3 --retry-delay 2 \
             --connect-timeout 30 --max-time 600 --output "$out" "$url" \
          || { echo "FAILED to download $url" >&2; exit 1; }; \
        size=$(stat -c%s "$out"); \
        [ "$size" -ge "$least" ] \
          || { echo "FAILED: $out is $size bytes, expected at least $least" >&2; exit 1; }; \
        head -c 2 "$out" | od -An -tx1 | tr -d ' \n' | grep -q '^ffd8' \
          || { echo "FAILED: $out is not a JPEG, the server likely returned an error page" >&2; exit 1; }; \
        echo "fetched $out ($size bytes)"; \
    }; \
    fetch "${NASA_EARTH_DAY}"   /tmp/earth.jpg      2000000; \
    fetch "${NASA_EARTH_NIGHT}" /tmp/earthnight.jpg 5000000; \
    for res in medres hires; do \
        mkdir -p "/usr/share/celestia/textures/$res"; \
        # Celestia loads "earth.*", so the files that come with it are removed.
        rm -f "/usr/share/celestia/textures/$res/earth.png" \
              "/usr/share/celestia/textures/$res/earth.jpg" \
              "/usr/share/celestia/textures/$res/earthnight.png" \
              "/usr/share/celestia/textures/$res/earthnight.jpg"; \
        cp /tmp/earth.jpg      "/usr/share/celestia/textures/$res/earth.jpg"; \
        cp /tmp/earthnight.jpg "/usr/share/celestia/textures/$res/earthnight.jpg"; \
    done; \
    rm -f /tmp/earth.jpg /tmp/earthnight.jpg; \
    test -s /usr/share/celestia/textures/medres/earth.jpg; \
    test -s /usr/share/celestia/textures/medres/earthnight.jpg

# Clouds with a higher resolution: an add-on by John van Vliet, made from the NASA Blue
# Marble image cloud_combined_8192.tif, and published on the Celestia Motherlode. He
# does not state any licence terms.
#
# The add-on sets the speed of the clouds (CloudSpeed) to 0. At the default speed of
# Celestia, clouds with this resolution appear as white stripes.
ARG CLOUD_ADDON=http://www.celestiamotherlode.net/creators/johnvanvliet/VT/EarthClouds_L0123.zip

RUN set -eu; \
    curl --fail --location --silent --show-error --retry 3 --retry-delay 2 \
         --connect-timeout 30 --max-time 900 --output /tmp/clouds.zip "${CLOUD_ADDON}" \
      || { echo "FAILED to download ${CLOUD_ADDON}" >&2; exit 1; }; \
    size=$(stat -c%s /tmp/clouds.zip); \
    [ "$size" -ge 70000000 ] \
      || { echo "FAILED: /tmp/clouds.zip is $size bytes, expected at least 70000000" >&2; exit 1; }; \
    head -c 2 /tmp/clouds.zip | od -An -tx1 | tr -d ' \n' | grep -q '^504b' \
      || { echo "FAILED: /tmp/clouds.zip is not a ZIP, the server likely returned an error page" >&2; exit 1; }; \
    unzip -q /tmp/clouds.zip -d /tmp/clouds \
      || { echo "FAILED to unpack /tmp/clouds.zip" >&2; exit 1; }; \
    test -d /tmp/clouds/extras/JohnVV \
      || { echo "FAILED: the archive does not hold extras/JohnVV as expected" >&2; exit 1; }; \
    cp -a /tmp/clouds/extras/JohnVV /usr/share/celestia/extras/; \
    rm -rf /tmp/clouds /tmp/clouds.zip; \
    test -s /usr/share/celestia/extras/JohnVV/EarthClouds.ssc \
      || { echo "FAILED: EarthClouds.ssc is missing, so the clouds would not load" >&2; exit 1; }; \
    test -s /usr/share/celestia/extras/JohnVV/textures/hires/EarthClouds.ctx \
      || { echo "FAILED: EarthClouds.ctx is missing, so the tiles would not be found" >&2; exit 1; }; \
    tiles=$(find /usr/share/celestia/extras/JohnVV/textures/hires/EarthClouds/level3 \
                 -name 'tx_*.png' | wc -l); \
    [ "$tiles" -eq 128 ] \
      || { echo "FAILED: expected 128 tiles at level3, found $tiles" >&2; exit 1; }; \
    echo "clouds installed: 8192x4096, $tiles tiles at the top level"

# Celestia looks for the Lua module of cubesat.ssc under these two names, and not in the
# directory of the add-on. module-shim.lua loads it from there.
COPY module-shim.lua /usr/share/celestia/celxx/orbitattitude-realtime.lua
COPY module-shim.lua /usr/share/celestia/orbitattitude-realtime.lua

ENTRYPOINT ["/usr/local/bin/celestia-entrypoint"]
