-- Coordinates use the skin's bottom-left origin. Keep legacy event IDs intact.
local header = {
    apiVersion = 2, requires = {"shape", "color", "group", "easing", "pointer", "named_event"},
    type = 9, name = "beatoraja default (lua)",
    w = 1280, h = 720, scene = 3000, input = 500, fadeout = 500,
    property = {}, filepath = {}
}

local function main()
    local skin = {}
    for k, v in pairs(header) do skin[k] = v end
    skin.group = {{id = "heading", children = {"title-mark", "title"}}}
    skin.color = {{id = "accent", value = "#E9B98F"}}
    skin.shape = {
        {id = "title-mark", type = "roundrect", radius = 2, color = "accent"},
        {id = "options-panel", type = "roundrect", radius = 12, color = "#2D2420"}
    }
    skin.source = {{id = "palette", path = "palette.png"}}
    skin.font = {{id = 0, path = "../../../font/VL-Gothic-Regular.ttf"}}
    skin.image = {
        {id = "white", src = "palette", x = 0, y = 0, w = 1, h = 1},
        {id = "nav-off", src = "palette", x = 1, y = 0, w = 1, h = 1},
        {id = "nav-on", src = "palette", x = 2, y = 0, w = 1, h = 1}
    }
    skin.imageset, skin.text, skin.destination = {}, {}, {}
    skin.skinpreview = {id = "skin-preview"}
    skin.skinSelect = {
        defaultCategory = 0, customOffsetStyle = 0, customPropertyCount = 6, customBMS = {}
    }
    -- Mocha-Repository dark palette
    local c = {
        bg = {33, 26, 23}, panel = {45, 36, 32}, field = {59, 47, 41},
        line = {96, 76, 65}, text = {244, 232, 222}, muted = {203, 185, 171},
        accent = {233, 185, 143}, well = {26, 20, 17}
    }
    local function place(id, x, y, w, h, color, extra)
        color = color or c.text
        local dest = {id = id, dst = {{x = x, y = y, w = w, h = h,
            r = color[1], g = color[2], b = color[3], a = 255}}}
        for k, v in pairs(extra or {}) do dest[k] = v end
        table.insert(skin.destination, dest)
    end
    local function rect(x, y, w, h, color) place("white", x, y, w, h, color) end
    local function text(id, label, x, y, w, size, color, ref, align)
        table.insert(skin.text, {id = id, font = 0, size = size, align = align or 0,
            constantText = label, ref = ref or 0, overflow = 1})
        place(id, x, y, w, size, color)
    end
    local function button(id, event, x, y, w, h, label, click, transparent)
        table.insert(skin.image, {id = id, src = "palette", x = 0, y = 0,
            w = 1, h = 1, act = event, click = click or 0})
        place(id, x, y, w, h, c.field)
        if transparent then
            skin.destination[#skin.destination].dst[1].a = 0
        else
            place("white", x, y, w, h, c.line,
                {mouseRect = {x = 0, y = 0, w = w, h = h}})
        end
        if label then
            text(id .. "-text", label, x + w / 2, y + (h - 16) / 2, w - 12, 16, c.text, nil, 1)
        end
    end

    rect(0, 0, 1280, 720, c.bg)
    rect(0, 0, 208, 720, c.panel)
    rect(208, 64, 1, 592, c.line)
    rect(0, 656, 1280, 1, c.line)
    rect(0, 0, 1280, 64, c.panel)
    rect(0, 64, 1280, 1, c.line)
    table.insert(skin.destination, {id = "heading", loop = 180, dst = {
        {time = 0, x = 16, y = 678, a = 0},
        {time = 180, x = 24, a = 255, easing = "easeOutCubic"}
    }})
    place("title-mark", 0, 0, 4, 22, {255,255,255})
    text("title", "スキン設定", 16, 0, 240, 26, c.text)

    -- All 19 categories remain visible, grouped by purpose.
    local groups = {
        {title = "SCREENS", items = {
            {5, "選曲"}, {6, "曲決定"}, {7, "リザルト"}, {15, "コースリザルト"},
            {8, "キーコンフィグ"}, {9, "スキン設定"}, {10, "サウンドセット"}, {11, "テーマ"}}},
        {title = "PLAY", items = {
            {0, "7 KEYS"}, {2, "14 KEYS"}, {1, "5 KEYS"}, {3, "10 KEYS"},
            {4, "9 KEYS"}, {16, "24 KEYS"}, {17, "24 KEYS DOUBLE"}}},
        {title = "BATTLE", items = {
            {12, "7 KEYS BATTLE"}, {13, "5 KEYS BATTLE"},
            {14, "9 KEYS BATTLE"}, {18, "24 KEYS BATTLE"}}}
    }
    local y = 628
    for gi, group in ipairs(groups) do
        text("group-" .. gi, group.title, 24, y, 160, 12, c.muted)
        y = y - 29
        for _, item in ipairs(group.items) do
            local id, label = item[1], item[2]
            local event = id < 16 and 170 + id or 386 + id - 16
            local name = "type-" .. id
            table.insert(skin.imageset, {id = name, images = {"nav-off", "nav-on"}, act = event, ref = event})
            place(name, 12, y, 184, 24, {255, 255, 255})
            text(name .. "-label", label, 24, y + 5, 164, 14, c.text)
            y = y - 24
        end
        y = y - 10
    end

    text("preview-heading", "PREVIEW", 232, 622, 200, 13, c.accent)
    text("preview-note", "クリックで一時停止 / 再開", 832, 622, 360, 13, c.muted, nil, 2)
    rect(231, 269, 602, 340, c.line)
    rect(232, 270, 600, 338, c.well)
    place("skin-preview", 232, 270, 600, 337.5, {255, 255, 255})
    button("preview-pause-hit", 192, 232, 270, 600, 337.5, nil, 0, true)

    -- Changing skins has a dedicated hit area, separate from preview pause.
    text("skin-heading", "使用するスキン", 232, 234, 400, 14, c.muted)
    button("change-skin", 190, 232, 176, 600, 44, nil, 2)
    skin.image[#skin.image].onWheel = "change_skin"
    text("skin-prev", "<", 248, 189, 24, 18, c.accent)
    text("skin-name", nil, 532, 189, 504, 18, c.text, 50, 1)
    text("skin-next", ">", 804, 189, 24, 18, c.accent)
    text("skin-help", "左側で前のスキン / 右側で次のスキン", 232, 150, 600, 13, c.muted)
    button("restart", 191, 232, 94, 128, 34, "最初から")
    button("pause", 192, 368, 94, 128, 34, "停止 / 再開")
    button("seek", 193, 504, 94, 168, 34, "-5秒     /     +5秒", 2)
    button("scenario", 194, 680, 94, 152, 34, "シナリオ切替", 2)

    place("options-panel", 856, 88, 400, 556, {255,255,255})
    text("custom-heading", "カスタマイズ", 876, 610, 320, 22, c.text)
    text("custom-help", "左右で変更 / 色・文字は中央をクリックして入力", 876, 582, 344, 13, c.muted)
    for i = 1, 6 do
        local rowY = 498 - (i - 1) * 78
        text("custom-label-" .. i, nil, 876, rowY + 39, 344, 15, c.muted, 99 + i)
        button("button-custom-" .. i, 219 + i, 876, rowY, 344, 32, nil, 2)
        text("custom-prev-" .. i, "<", 886, rowY + 8, 16, 16, c.accent)
        text("custom-value-" .. i, nil, 1048, rowY + 7, 280, 17, c.text, 109 + i, 1)
        text("custom-next-" .. i, ">", 1200, rowY + 8, 16, 16, c.accent)
    end
    skin.slider = {{id = "scroll", src = "palette", x = 0, y = 0, w = 1, h = 1,
        angle = 2, range = 390, type = 7}}
    rect(1238, 108, 4, 418, c.line)
    place("scroll", 1236, 498, 8, 28, c.accent)
    text("scroll-help", "ホイールで項目をスクロール", 876, 92, 344, 12, c.muted)

    text("footer-escape", "ESC  保存して戻る", 24, 25, 280, 15, c.text)
    text("footer-preview", "F7〜F11 操作   Ctrl+F7 再読込", 232, 25, 400, 14, c.muted)
    text("footer-side", "F5  1P / 2P切替（個別設定時）", 1232, 25, 430, 14, c.muted, nil, 2)
    return skin
end

return {header = header, main = main}
