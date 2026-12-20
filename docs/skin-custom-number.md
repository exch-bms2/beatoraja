# Skin custom numbers (`number`)

JSON and Lua skins can declare numeric options that the player edits in the skin
configuration screens (in-game skin select and the launcher), next to the existing
`property` (choices), `filepath` and `offset` items. This is a settings item, not a
display object: it is unrelated to the `value` number objects.

```lua
local header = {
    type = 0, name = "My skin",
    category = {
        {name = "Judge", item = {"fs"}},
    },
    number = {
        {category = "fs", name = "FAST/SLOW threshold (ms)", min = 0, max = 50, def = 10},
        {name = "Judge display time (ms)", min = 100, max = 1000, def = 500},
    },
}
```

The JSON form uses the same top-level key and fields:

```json
"number": [
    {"category": "fs", "name": "FAST/SLOW threshold (ms)", "min": 0, "max": 50, "def": 10}
]
```

## Fields

- `name`: display label and default storage key. Set `id` for a [stable storage key](skin-settings.md).
- `min`, `max`: inclusive integer range. A reversed range is swapped.
- `def`: default, clamped to the range. Used until the player changes the value.
- `category`: optional, as for the other custom items.

Values are integers. They are saved per skin in the skin configuration as
`"number": [{"name": ..., "value": ...}]`; a saved value outside the declared range is
clamped when the skin loads.

## Reading the value in Lua

`skin_config.number[id or name]` holds the saved value, or `def` when nothing is saved.
This is currently the only way to read a number: JSON skins can declare and edit numbers,
but have no reference that uses them.

```lua
local threshold = skin_config and skin_config.number and skin_config.number["Judge display time (ms)"] or 500
```

Players that do not support `number` leave `skin_config.number` nil, so keep a fallback
like the one above if the skin should also run on them. Unknown header keys are ignored
by JSON parsing, so declaring `number` does not break those players.
