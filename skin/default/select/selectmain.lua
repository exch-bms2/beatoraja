-- Sample music select screen for skin API 2.
-- Shows the generic list, the automatic layout and their motion; see docs/skin-ui.md and docs/skin-settings.md.
local header = {
	type = 5, apiVersion = 2,
	requires = {"shape", "color", "group", "group.nested", "group.layout", "group.layout.motion", "easing",
		"pointer", "ninepatch", "anchor", "mask", "effect.layer", "named_ref", "named_event",
		"select_context", "list.select", "list.ranking", "list.motion", "setting_id", "setting_color"},
	name = "beatoraja sample select (lua)",
	w = 1280,
	h = 720,
	scene = 3000,
	input = 200,
	fadeout = 300,
	number = {{id = "motion", name = "動きの時間（ミリ秒、0で動きなし）", min = 0, max = 400, def = 150}},
	setting = {{id = "accent", name = "アクセント色", type = "color", def = "#E9B98F"}},
	property = {},
	filepath = {}
}

local function main()
	local state = require("main_state")
	local motion = skin_config.number.motion
	local accent = skin_config.color.accent
	local skin = {}
	for k, v in pairs(header) do skin[k] = v end
	skin.color = {
		{id = "bg", value = "#1B1512"}, {id = "bg2", value = "#2B211D"}, {id = "panel", value = "#3A2F2A"},
		{id = "field", value = "#4E4039"}, {id = "folder", value = "#4A3A44"}, {id = "line", value = "#735B4E"},
		{id = "text", value = "#F4E8DE"}, {id = "muted", value = "#CBB9AB"},
		{id = "accent", value = accent}, {id = "glow", value = accent:sub(1, 7) .. "30"}
	}
	skin.source = {{id = "panel", path = "panel.png"}, {id = "lamp", path = "../lamp.png"}}
	skin.font = {{id = 0, path = "../../../font/VL-Gothic-Regular.ttf"}}
	skin.image, skin.imageset, skin.shape, skin.text = {}, {}, {}, {}
	skin.group, skin.destination = {}, {}

	-- Helpers. Objects are drawn in the order of these calls; a layout arranges them in the order of `children`.
	local function place(id, dst, extra)
		local d = {id = id, dst = dst[1] and dst or {dst}}
		for k, v in pairs(extra or {}) do d[k] = v end
		table.insert(skin.destination, d)
	end
	local function group(id, children, layout, dst, extra)
		if layout then layout.duration = motion end
		table.insert(skin.group, {id = id, children = children, layout = layout})
		place(id, dst or {}, extra)
	end
	-- `source` is a constant, a reference such as {ref = "title"}, or a function returning the text.
	local function text(id, source, dst, extra)
		local t = {id = id, font = 0, size = dst.h, overflow = 1}
		if type(source) == "function" then t.value = source
		elseif type(source) == "table" then for k, v in pairs(source) do t[k] = v end
		else t.constantText = source end
		table.insert(skin.text, t)
		dst.color = dst.color or "text"
		place(id, dst, extra)
	end
	local function shape(id, color, dst, extra)
		local s = {id = id, type = "rect", color = color}
		for k, v in pairs(extra and extra.shape or {}) do s[k] = v end
		table.insert(skin.shape, s)
		local e = {}
		for k, v in pairs(extra or {}) do if k ~= "shape" then e[k] = v end end
		place(id, dst, e)
	end
	-- A rounded background. Without a `dst` it covers the group, which then needs a layout.
	local function rounded(id, color, extra, dst)
		table.insert(skin.image, {id = id, src = "panel", x = 0, y = 0, w = 32, h = 32, ninepatch = {11, 11, 11, 11}})
		local e = {fill = dst == nil}
		for k, v in pairs(extra or {}) do e[k] = v end
		dst = dst or {w = 32, h = 32}
		dst.color = color
		place(id, dst, e)
	end
	-- A pill as wide as its text. `event` makes it a button.
	local function chip(id, source, op, event, color)
		group(id, {id .. "_back", id .. "_text"}, {fit = "both", padding = {left = 12, right = 12, top = 8, bottom = 8}},
			nil, {op = op})
		rounded(id .. "_back", color or "field", {onClick = event})
		text(id .. "_text", source, {w = 200, h = 16}, {autoWidth = true})
	end
	-- main_state.number is a minimum integer when there is no value.
	local function number(id, format)
		return function()
			local n = state.number(id)
			return n > -2147483648 and string.format(format or "%d", n) or "-"
		end
	end
	local function pad(x, y) return {left = x, right = x, top = y, bottom = y} end

	-- Background
	shape("bg", "bg", {x = 0, y = 0, w = 1280, h = 720}, {shape = {type = "gradient", endColor = "bg2"}})

	-- Left column: the cards below move when the one above grows or shrinks.
	group("left", {"song", "score", "ranking"}, {type = "column", gap = 14, fit = "height"},
		{{time = 0, x = -40, y = 0, w = 640, a = 0}, {time = 300, x = 0, a = 255, easing = "easeOutCubic"}},
		{anchor = "top-left", margin = {left = 28, top = 24}, loop = 300})

	-- The selected bar. Without a stage file the image takes no space, and the texts move to the left.
	group("song", {"song_back", "head", "tags"}, {type = "column", gap = 16, fit = "height", padding = pad(24, 22)}, {w = 640})
	rounded("song_back", "panel")
	group("head", {"cover", "names"}, {gap = 20, fit = "both"})
	group("cover", {"-100"}, nil, {w = 200, h = 150}, {op = {"stagefile"}, mask = "roundrect", maskRadius = 0.08})
	place("-100", {w = 200, h = 150})
	group("names", {"title", "subtitle", "artist", "songs", "course1", "course2", "course3", "course4"},
		{type = "column", gap = 8, fit = "height"}, {w = 372})
	text("title", {ref = "title", wrapping = true}, {w = 372, h = 30})
	text("subtitle", {ref = "subtitle"}, {w = 372, h = 18, color = "muted"})
	text("artist", {ref = "fullartist"}, {w = 372, h = 18, color = "muted"})
	text("songs", number("folder_totalsongs", "%d 曲"), {w = 372, h = 18, color = "muted"}, {
		op = {"select_folderbar"}, draw = function() return state.number("folder_totalsongs") > 0 end})
	for i = 1, 4 do
		text("course" .. i, {ref = "coursetitle" .. i}, {w = 372, h = 18, color = "muted"})
	end
	group("tags", {"genre", "level", "bpm", "notes"}, {gap = 8, fit = "both"}, nil, {op = {"select_somgbar"}})
	chip("genre", {ref = "genre"})
	chip("level", number("playlevel", "Lv. %d"))
	chip("bpm", function()
		local min, max = state.number("minbpm"), state.number("maxbpm")
		return min == max and "BPM " .. max or "BPM " .. min .. "-" .. max
	end)
	chip("notes", number("totalnotes", "%d NOTES"))

	-- Score and buttons. Buttons of replays that do not exist leave no gap.
	local playable = {"playablebar"}
	group("score", {"score_back", "cells", "buttons"}, {type = "column", gap = 14, fit = "height", padding = pad(24, 18)},
		{w = 640}, {op = playable})
	rounded("score_back", "panel")
	group("cells", {"cell1", "cell2", "cell3", "cell4", "cell5"}, {fit = "both"})
	local lamps = {[0] = "NO PLAY", "FAILED", "ASSIST EASY", "LIGHT ASSIST", "EASY", "NORMAL", "HARD", "EX HARD",
		"FULL COMBO", "PERFECT", "MAX"}
	local function cell(i, w, label, value)
		local id = "cell" .. i
		group(id, {id .. "_label", id .. "_value"}, {type = "column", gap = 6, fit = "height"}, {w = w})
		text(id .. "_label", label, {w = w - 12, h = 14, color = "muted"})
		text(id .. "_value", value, {w = w - 12, h = 22})
	end
	cell(1, 160, "クリア", function() return lamps[state.event_index("cleartype")] or "-" end)
	cell(2, 118, "EX SCORE", number("score"))
	cell(3, 118, "スコアレート", function()
		local rate, dot = state.number("score_rate"), state.number("score_rate_afterdot")
		return rate >= 0 and string.format("%d.%02d%%", rate, dot) or "-"
	end)
	cell(4, 98, "MIN BP", number("misscount"))
	cell(5, 98, "コンボ", number("maxcombo"))
	group("buttons", {"play", "auto", "practice", "replay1", "replay2", "replay3", "replay4"}, {gap = 8, fit = "both"})
	chip("play", "プレイ", nil, "play", "line")
	chip("auto", "オート", nil, "autoplay")
	chip("practice", "練習", {"select_somgbar"}, "practice")
	for i = 1, 4 do
		chip("replay" .. i, "リプレイ" .. i, {"replaydata_exist_" .. i}, "replay" .. i)
	end

	-- Internet ranking, while there is one
	local lampImages = {}
	for i = 0, 10 do
		lampImages[i + 1] = "lamp" .. i
		table.insert(skin.image, {id = "lamp" .. i, src = "lamp", x = 0, y = i * 30, w = 30, h = 30, divx = 2, cycle = 100})
	end
	table.insert(skin.imageset, {id = "ranking_lamp", ref = "$item.clear", images = lampImages})
	table.insert(skin.imageset, {id = "bar_lamp", ref = "$item.clear", images = lampImages})
	table.insert(skin.shape, {id = "ranking_you", type = "rect", color = "glow"})
	for _, name in ipairs({"rank", "name", "exscore"}) do
		table.insert(skin.text, {id = "ranking_" .. name, font = 0, size = 16, ref = "$item." .. name, overflow = 1,
			align = name == "name" and 0 or 2})
	end
	local ROW = 24
	skin.rowTemplate = {{id = "player", destination = {
		{id = "ranking_you", when = "you", dst = {{w = 592, h = ROW}}},
		{id = "ranking_lamp", dst = {{x = 0, y = 3, w = 6, h = 18}}},
		{id = "ranking_rank", dst = {{x = 52, y = 4, w = 40, h = 16, color = "muted"}}},
		{id = "ranking_name", dst = {{x = 68, y = 4, w = 400, h = 16, color = "text"}}},
		{id = "ranking_exscore", dst = {{x = 588, y = 4, w = 100, h = 16, color = "text"}}}
	}}}
	group("ranking", {"ranking_back", "ranking_title", "ranking_rows"},
		{type = "column", gap = 8, fit = "height", padding = pad(24, 16)}, {w = 640},
		{op = playable, draw = function() return state.number("ir_totalplayer") > 0 end})
	rounded("ranking_back", "panel")
	text("ranking_title", function()
		local rank, total = state.number("ir_rank"), state.number("ir_totalplayer")
		return rank > 0 and string.format("ランキング  %d / %d", rank, total) or string.format("ランキング  %d 人", total)
	end, {w = 592, h = 14, color = "muted"})
	group("ranking_rows", {"players"}, nil, {w = 592, h = ROW * 5})
	place("players", {})

	-- Right column: the song bars run behind a cursor that stays in the middle.
	local BAR, LINES = 42, 13
	group("right", {"directory", "position", "bars", "cursor"}, nil,
		{{time = 0, x = 40, y = 0, w = 544, h = 590, a = 0}, {time = 300, x = 0, a = 255, easing = "easeOutCubic"}},
		{anchor = "top-right", margin = {right = 28, top = 24}, loop = 300})
	text("directory", {ref = "directory"}, {x = 44, y = 562, w = 380, h = 18, color = "accent"})
	text("position", {align = 2, value = function()
		local c = state.select_context()
		return c and c.index and string.format("%d / %d", c.index, c.count) or ""
	end}, {x = 544, y = 562, w = 110, h = 18, color = "muted"})
	for id, color in pairs({bar = "panel", bar_folder = "folder", bar_missing = "#1B1512A0", bar_back = "field"}) do
		table.insert(skin.shape, {id = id, type = "rect", color = color})
	end
	table.insert(skin.text, {id = "bar_level", font = 0, size = 18, ref = "$item.level", align = 1})
	table.insert(skin.text, {id = "bar_title", font = 0, size = 18, ref = "$item.title", overflow = 1})
	table.insert(skin.text, {id = "bar_score", font = 0, size = 14, ref = "$item.exscore", align = 2})
	table.insert(skin.text, {id = "bar_back_text", font = 0, size = 16, constantText = "◀", align = 1})
	local function inFolder() return state.text("directory") ~= "" end
	table.insert(skin.rowTemplate, {id = "bar", destination = {
		{id = "bar", action = "select", dst = {{x = 44, w = 500, h = BAR - 3}}},
		{id = "bar_folder", when = "folder", dst = {{x = 44, w = 500, h = BAR - 3}}},
		{id = "bar_lamp", dst = {{x = 44, w = 6, h = BAR - 3}}},
		{id = "bar_level", dst = {{x = 74, y = 10, w = 36, h = 18, color = "accent"}}},
		{id = "bar_title", dst = {{x = 100, y = 10, w = 370, h = 18, color = "text"}}},
		{id = "bar_score", dst = {{x = 534, y = 12, w = 60, h = 14, color = "muted"}}},
		{id = "bar_missing", when = "missing", dst = {{x = 44, w = 500, h = BAR - 3}}},
		{id = "bar_back", when = "selected", draw = inFolder, action = "back", dst = {{w = 38, h = BAR - 3}}},
		{id = "bar_back_text", when = "selected", draw = inFolder, dst = {{x = 19, y = 11, w = 30, h = 16, color = "accent"}}}
	}})
	skin.list = {
		{id = "players", source = "ranking", template = "player", x = 0, y = ROW * 4, rowHeight = ROW, visibleRows = 5,
			duration = motion},
		{id = "bars", source = "select.bars", template = "bar", x = 0, y = BAR * (LINES - 1), rowHeight = BAR,
			visibleRows = LINES, cursorRow = 7, wrap = true, duration = motion}
	}
	place("bars", {})
	shape("cursor", "glow", {x = 44, y = BAR * 6, w = 500, h = BAR - 3}, {shape = {borderColor = "accent", borderWidth = 2}})

	-- Bottom right: the buttons keep to the edge while their labels change.
	group("tools", {"search", "filter", "sort", "lnmode", "panel_1", "panel_2", "panel_3"}, {gap = 8, fit = "both"}, nil,
		{anchor = "bottom-right", margin = {right = 28, bottom = 24}})
	group("search", {"search_back", "search_label", "search_text"}, nil, {w = 220, h = 32})
	rounded("search_back", "field", nil, {w = 220, h = 32})
	text("search_label", "検索", {x = 12, y = 8, w = 40, h = 16, color = "muted"})
	text("search_text", {ref = "searchword", editable = true}, {x = 54, y = 8, w = 154, h = 16})
	chip("filter", {ref = "mode"}, nil, "mode")
	chip("sort", {ref = "sort"}, nil, "sort")
	chip("lnmode", function() return ({[0] = "LN", "CN", "HCN"})[state.event_index("lnmode")] or "LN" end, nil, "lnmode")
	chip("panel_1", "オプション", nil, "panel1", "line")
	chip("panel_2", "アシスト", nil, "panel2", "line")
	chip("panel_3", "詳細", nil, "panel3", "line")

	-- Option panels. They also open while the start and select keys are held.
	local function opened(n) return state.option("select_panel" .. n) end
	shape("dim", "#00000090", {x = 0, y = 0, w = 1280, h = 720}, {
		draw = function() return opened(1) or opened(2) or opened(3) end,
		onClick = function()
			for n = 1, 3 do if opened(n) then state.event_exec("panel" .. n) end end
		end})
	-- Each row is {label, value function or {image index, first name, ...}, event, op or draw}.
	local function panel(n, title, rows)
		local id = "options" .. n
		local children = {id .. "_back", id .. "_title"}
		for i = 1, #rows do table.insert(children, id .. "_" .. i) end
		group(id, children, {type = "column", gap = 6, fit = "height", padding = pad(24, 22)}, {w = 520},
			{anchor = "center", op = {"select_panel" .. n}})
		rounded(id .. "_back", "panel", {onClick = function() end})
		text(id .. "_title", title, {w = 472, h = 20, color = "accent"})
		for i, row in ipairs(rows) do
			local rid, value = id .. "_" .. i, row[2]
			if type(value) == "table" then
				value = function() return row[2][state.event_index(row[2][1]) + 2] or "-" end
			end
			group(rid, {rid .. "_field", rid .. "_label", rid .. "_value"}, nil, {w = 472, h = 34}, row[4])
			shape(rid .. "_field", row[3] and "field" or "panel", {x = 0, y = 0, w = 472, h = 34},
				{onClick = row[3], onRightClick = row[3]})
			text(rid .. "_label", row[1], {x = 14, y = 9, w = 200, h = 16, color = "muted"})
			text(rid .. "_value", {align = 2, value = value}, {x = 458, y = 9, w = 230, h = 16})
		end
	end
	local function random(name)
		return {name, "OFF", "MIRROR", "RANDOM", "R-RANDOM", "S-RANDOM", "SPIRAL", "H-RANDOM", "ALL-SCR", "RANDOM-EX", "S-RANDOM-EX"}
	end
	-- One row for option_dp (0 OFF, 1 FLIP, 2 DOUBLE BATTLE, 3 with automatic scratch) and BATTLE (4, 5 with automatic
	-- scratch), which are separate settings of the main program.
	local function battle() return state.event_index("battle") == 1 end
	local function double()
		return battle() and 4 + state.event_index("double_mirror_scratch") or state.event_index("option_dp")
	end
	local function changeDouble(step)
		local target = (double() + (step < 0 and 5 or 1)) % 6
		if battle() ~= (target >= 4) then state.event_exec("battle") end
		if target >= 4 then
			if double() ~= target then state.event_exec("double_mirror_scratch") end
		else
			for _ = 1, 3 do
				if double() ~= target then state.event_exec("optiondp") end
			end
		end
	end
	local function gauge(name) return {name, "ASSIST EASY", "EASY", "NORMAL", "HARD", "EX-HARD", "HAZARD"} end
	panel(1, "オプション", {
		{"譜面配置 1P", random("option_1p"), "option1p"},
		{"譜面配置 2P", random("option_2p"), "option2p"},
		{"ゲージ", gauge("gaugetype_1p"), "gauge1p"},
		{"ゲージ 2P", gauge("gaugetype_2p"), "gauge2p", {draw = battle}},
		{"ダブルプレイ", function()
			return ({[0] = "OFF", "FLIP", "DOUBLE BATTLE", "DOUBLE BATTLE AS", "BATTLE", "BATTLE AS"})[double()] or "-"
		end, changeDouble},
		{"ハイスピード固定", {"hsfix", "OFF", "START BPM", "MAX BPM", "MAIN BPM", "MIN BPM"}, "hsfix"}
	})
	local function toggle(name) return {name, "OFF", "ON"} end
	panel(2, "アシスト", {
		{"判定幅の変更", toggle("customjudge")},
		{"スクロール", {"scrollmode", "OFF", "REMOVE", "ADD"}, "scrollmode"},
		{"判定エリア表示", toggle("showjudgearea")},
		{"ロングノート", {"longnotemode", "OFF", "REMOVE", "ADD LN", "ADD CN", "ADD HCN", "ADD ALL"}, "longnotemode"},
		{"処理済みノーツ表示", toggle("markprocessednote")},
		{"BPMガイド", toggle("bpmguide")},
		{"地雷ノーツ", {"minemode", "OFF", "REMOVE", "ADD RANDOM", "ADD NEAR", "ADD ALL"}, "minemode"}
	})
	panel(3, "詳細", {
		{"BGA", {"bga", "ON", "AUTOPLAY", "OFF"}, "bga"},
		{"ゲージ自動変更", {"gaugeautoshift", "OFF", "CONTINUE", "SURVIVAL TO GROOVE", "BEST CLEAR", "SELECT TO UNDER"}, "gaugeautoshift"},
		{"ノーツ表示時間", number("duration"), "duration1p"},
		{"判定タイミング", number("notesdisplaytiming", "%+d"), "notesdisplaytiming"}
	})

	-- Fade out
	shape("fade", "#000000", {{time = 0, x = 0, y = 0, w = 1280, h = 720, a = 0}, {time = 300, a = 255}}, {timer = 2, loop = 300})
	return skin
end

return {header = header, main = main}
