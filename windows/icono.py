"""Junta los PNG del logo en un .ico: python icono.py <carpeta del logo> <salida.ico>.

Un .ico admite los PNG tal cual (desde Windows Vista): solo hay que escribir
delante el indice, asi que no hace falta ninguna libreria de imagenes.
"""
import os
import struct
import sys

logo, salida = sys.argv[1:3]
tamanyos = (16, 24, 32, 48, 64, 128, 256)
imagenes = []
for t in tamanyos:
    with open(os.path.join(logo, "logo-%d.png" % t), "rb") as f:
        imagenes.append(f.read())

indice = struct.pack("<HHH", 0, 1, len(imagenes))
posicion = len(indice) + 16 * len(imagenes)
for t, png in zip(tamanyos, imagenes):
    # 256 no cabe en un byte: se escribe 0.
    indice += struct.pack("<BBBBHHII", t % 256, t % 256, 0, 0, 1, 32, len(png), posicion)
    posicion += len(png)
with open(salida, "wb") as f:
    f.write(indice + b"".join(imagenes))
