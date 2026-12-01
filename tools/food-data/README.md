# Built-in basic foods (decision #62)

`generate.py` turns USDA FoodData Central **SR Legacy** (public domain, CC0) into
`core-model/src/commonMain/kotlin/dev/jandoant/fuel/core/food/BuiltInFoodData.kt`.

- `foods.csv`: USDA NDB number, stable key (part of the row ids, never rename), German name with its state
  (raw/cooked, peeled/with skin, dried/canned), English name, German search words, category.
- `portions.txt`: typical portions per food (`name=grams`, `*` = default unit).

```sh
curl -LO https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip
unzip FoodData_Central_sr_legacy_food_csv_2018-04.zip -d usda
python3 tools/food-data/generate.py usda/FoodData_Central_sr_legacy_food_csv_2018-04
```

Then run `./gradlew :core-model:jvmTest` (`BuiltInFoodsTest` checks completeness and plausibility).
