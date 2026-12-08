# Safety

**This rig is for a model eye only.** Nobody's eye goes behind it, including your own, a friend's or an animal's, until the measurements below exist and a qualified person has reviewed them in writing.

## Why the 20D lens matters

The 20D lens focuses the LED into a small spot at the pupil and spreads that light over the retina behind it. How bright the LED looks from the front tells you nothing about the retina. What matters is the power that gets through the pupil and the area of retina it lands on.

Never look into the LED through the 20D as a quick check. The lens concentrates the light into a small, bright spot.

## What has been measured

Only the electrical side: the LED current, 16.3 to 16.7 mA on the prototype. Nobody has measured the light. A phone camera or a lux meter cannot stand in for that measurement: a lux meter weights light by how bright it looks, not by its hazard to the retina.

## What to measure before any human eye

Do all of it with the rig assembled, the model eye removed and everything at its worst: fresh cells, polarising film out (film can fall out) and the LED at full output.

1. **Spectrum** of the LED, 380 to 1400 nm or the instrument's limit, with a fibre spectrometer. You need to see any ultraviolet or infrared and how much light falls in the 440 to 470 nm blue band.
2. **Power through the pupil plane**, with a calibrated power meter behind round apertures of 3 mm and 7 mm, placed at the model eye's pupil position. Record the instrument's calibration date and uncertainty.
3. **Retinal field size**, from the geometry and checked on the model eye. Retinal irradiance is the power from step 2 divided by that area.
4. **Hazard weighting.** Weight the spectrum for blue-light and thermal retinal hazard (ICNIRP 2013, Table 2) and compare the result with the limits for the exposure time you would use, plus a margin. ISO 15004-2 is the standard for light hazard from ophthalmic instruments.
5. **Worst case.** Repeat at battery states from fresh to nearly flat and at each pupil size, and report the worst.
6. **Review.** A qualified person, for example a university optical radiation or laser safety officer, reviews steps 1 to 5 in writing. Any human participant also needs the ethics approval your institution requires.

Universities often own the instruments for steps 1 and 2. Ask a physics, optometry or engineering lab before you buy anything.

## Electrical

- Keep the resistor in series with the LED. A 3 x AAA pack across a bare LED destroys it and can burn.
- Long LED leg to the positive side, through the resistor.
- Alkaline cells only, all the same age.
- No dimmer or variable resistor. A fixed current keeps the light level repeatable, which is what makes the measurements above mean anything.
- A correct resistor makes the circuit safe for the LED. It says nothing about the retina.

## References

- International Commission on Non-Ionizing Radiation Protection. ICNIRP guidelines on limits of exposure to incoherent visible and infrared radiation. *Health Physics* 2013;105(1):74-96.
- Solyman et al. *Pan African Medical Journal* 2022;43:15 ([PMC9674527](https://pmc.ncbi.nlm.nih.gov/articles/PMC9674527/)). They measured the torch light of nine or ten phones through a Volk 20D lens at 25 cm from the phone, the same geometry as this rig. Their methods text says four iPhones and five Android phones; their Table 1 marks ten phones as their own and adds five more from earlier papers, 15 rows in all. Those were phone torches; their numbers do not clear this rig's LED.
- ISO 15004-2, Ophthalmic instruments: fundamental requirements and test methods, Part 2: light hazard protection.

Not a medical device. Not for clinical use.
