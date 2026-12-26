# Старий варіант планки й кронштейнів · Old version of the rail and brackets

![Старий варіант: гайки в суцільному пазу. Old version: nuts in one long slot](../../docs/sborka/snimki/old-rail-exploded.jpg)

## Українською

Планка 8 і кронштейни 9, 10 випуску 2 (25.12.2026). Новий варіант — [`../rail.scad`](../rail.scad) і [`../stl`](../stl). Деталі двох варіантів **не поєднуються**: ставити або всі старі, або всі нові.

| Файл | Що це | Друк (PETG, шар 0,2 мм) |
|---|---|---|
| `stl/old-rail.stl` | планка | низом, 5 стінок, 40 %, підтримки в пазах |
| `stl/old-arm-r.stl`, `stl/old-arm-l.stl` | кронштейни R і L | пластиною на стіл, 5 стінок, 50 % |
| `stl/old-rail-test-flange.stl` | пробний фланець: прикласти до клітки до друку планки | як є, 4 стінки, 30 % |
| `rail_old.scad` | модель | |

**Чому його замінено.** Кронштейни відпадали. Губки паза друкуються в повітрі й провисають, а дві гайки M4 поруч не стають: між гвинтами 6 мм, гайка завширшки 7 мм.

**Якщо ставити його:**

- планку друкувати з підтримками в обох пазах, потім вичистити їх;
- на кожен кронштейн замість двох гайок — сталева смужка 7 × 3 × 20 мм із двома різьбами M4 через 6 мм, заведена в паз із переднього торця. Гвинти M4 × 20 — без шайб;
- мотори кріпити гвинтами M3 × 16 із циліндричною головкою (DIN 912), не потайними;
- об'єктив Olympus 14-45 з ним не працює: головка гвинта M3 впирається у фланець планки.

На моделі смужка входить у паз. На камері такий вузол не випробувано.

## English

Rail 8 and brackets 9, 10 of issue 2 (25 Dec 2026). The new version is [`../rail.scad`](../rail.scad) and [`../stl`](../stl). Parts of the two versions **do not fit each other**: use either all the old ones or all the new ones.

| File | What it is | Printing (PETG, 0.2 mm layer) |
|---|---|---|
| `stl/old-rail.stl` | the rail | underside down, 5 walls, 40 %, supports in the slots |
| `stl/old-arm-r.stl`, `stl/old-arm-l.stl` | brackets R and L | plate on the bed, 5 walls, 50 % |
| `stl/old-rail-test-flange.stl` | the test flange: hold it against the cage before printing the rail | as it is, 4 walls, 30 % |
| `rail_old.scad` | the model | |

**Why it was replaced.** The brackets came off. The lips of the slot are printed in mid-air and sag, and two M4 nuts do not fit side by side: the screws are 6 mm apart and a nut is 7 mm wide.

**If you use it:**

- print the rail with supports in both slots, then clean them out;
- for each bracket use a 7 × 3 × 20 mm steel strip with two M4 threads 6 mm apart instead of the two nuts, slid into the slot from the front end. The M4 × 20 screws go without washers;
- fasten the motors with M3 × 16 cap screws (DIN 912), not countersunk ones;
- the Olympus 14-45 lens does not work with it: the head of an M3 screw runs into the flange of the rail.

In the model the strip fits the slot. The joint has not been tried on a camera.
