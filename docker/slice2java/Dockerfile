# Compilador de Slice de ZeroC (slice2java 3.7) para máquinas sin zeroc-ice-compilers ni permisos de administrador.
# Lo usa scripts/sala/slice2java-docker.sh; no lleva el runtime de Ice (ese viene de Maven: com.zeroc:ice:3.7.10).
FROM ubuntu:24.04
RUN apt-get update \
 && apt-get install -y --no-install-recommends wget ca-certificates gnupg \
 && wget -q https://download.zeroc.com/ice/3.7/ubuntu24.04/ice-repo-3.7_1.0.0_all.deb -O /tmp/ice-repo.deb \
 && dpkg -i /tmp/ice-repo.deb && rm /tmp/ice-repo.deb \
 && apt-get update \
 && apt-get install -y --no-install-recommends zeroc-ice-compilers \
 && rm -rf /var/lib/apt/lists/* \
 && slice2java --version
ENTRYPOINT ["slice2java"]
