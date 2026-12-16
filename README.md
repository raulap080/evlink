# EVLink (nom de treball)

App Android independent per a una moto elèctrica: connexió automàtica per Bluetooth LE i lectura de dades
(bateria, km, temperatures). **Només lectura**: no envia ordres a la moto.

No és una app oficial ni pertany a cap fabricant.

## Compilar
Es compila amb GitHub Actions (workflow `Build APK`). Quan acaba, l'APK és a **Releases → "Última versió de prova"**.

## Primer ús
1. Instal·la l'APK (cal permetre "instal·lar apps d'aquesta font").
2. Ajustos → Concedir permisos.
3. Ajustos → Cercar moto (engegada i a prop) → tria-la.
4. Escriu el VIN (17 caràcters).
5. Activa "Connectar automàticament".

La moto només accepta una app connectada alhora: atura aquesta connexió abans de fer servir l'app oficial.

## Proves
`tools/check_decoder.py` comprova el decodificador amb un registre Bluetooth (btsnoop). `app/src/test` té les proves unitàries.
