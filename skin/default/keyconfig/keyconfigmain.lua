-- Key configuration screen. Coordinates use the skin's bottom-left origin.
-- IDs are listed in docs/keyconfig-skin.md.
local header = {
	type = 8, apiVersion = 2, requires = {"shape", "color", "pointer", "setting_id", "setting_color", "setting_string",
		"visible_when", "preset", "keyconfig.list"},
	name = "beatoraja default (lua)",
	w = 1280,
	h = 720,
	scene = 3000,
	input = 500,
	fadeout = 500,
	property = {
		{id = "layout", name = "表示", item = {
			{id = "controller", name = "コントローラー", op = 901},
			{id = "list", name = "一覧", op = 900}
		}}
	},
	number = {{id = "rows", name = "一覧の行数", min = 12, max = 20, def = 16, visibleWhen = {layout = "list"}}},
	setting = {
		{id = "accent", name = "アクセント色", type = "color", def = "#E9B98F"},
		{id = "title", name = "見出し", type = "string", def = "キーコンフィグ"}
	},
	preset = {
		{id = "standard", name = "標準レイアウト", values = {layout = "controller", accent = "#E9B98F", rows = 16}},
		{id = "compact", name = "コンパクト一覧", values = {layout = "list", accent = "#92D9CC", rows = 20}}
	},
	filepath = {}
}


local function main()
	local skin = {}
	local accent = skin_config and skin_config.color.accent or "#E9B98F"
	local title = skin_config and skin_config.string.title or "キーコンフィグ"
	local rows = skin_config and skin_config.number.rows or 16
	for k, v in pairs(header) do skin[k] = v end
	skin.color = {{id = "rim", value = accent}, {id = "disc", value = "#3B2F29"}}
	skin.shape = {{id = "spindle", type = "circle", color = "rim"}}
	skin.source = {{id = "palette", path = "palette.png"}}
	skin.font = {{id = 0, path = "../../../font/VL-Gothic-Regular.ttf"}}
	skin.image = {{id = "white", src = "palette", x = 0, y = 0, w = 1, h = 1}}
	skin.imageset, skin.value, skin.text, skin.slider, skin.destination = {}, {}, {}, {}, {}

	-- Mocha-Repository dark palette (same as the skin configuration screen)
	local c = {
		bg = {33, 26, 23}, panel = {45, 36, 32}, field = {59, 47, 41},
		line = {96, 76, 65}, text = {244, 232, 222}, muted = {203, 185, 171},
		accent = {tonumber(accent:sub(2,3),16), tonumber(accent:sub(4,5),16),
			tonumber(accent:sub(6,7),16), tonumber(accent:sub(8,9),16) or 255}, well = {38, 30, 27}, wait = {120, 62, 50}
	}
	-- Destinations placed while `view` is set also need those options
	-- (3115: shortcut editor, -3115: key config, 900: list view, 901: controller view).
	local view = nil
	local function place(id, x, y, w, h, color, extra)
		color = color or c.text
		local dest = {id = id, dst = {{x = x, y = y, w = w, h = h,
			r = color[1], g = color[2], b = color[3], a = color[4] or 255}}}
		for k, v in pairs(extra or {}) do dest[k] = v end
		if view then
			local op = {}
			for _, o in ipairs(view) do table.insert(op, o) end
			for _, o in ipairs(dest.op or {}) do table.insert(op, o) end
			dest.op = op
		end
		table.insert(skin.destination, dest)
	end
	local function rect(x, y, w, h, color, op) place("white", x, y, w, h, color, op and {op = op} or nil) end
	local function text(id, label, x, y, w, size, color, ref, align, op)
		table.insert(skin.text, {id = id, font = 0, size = size, align = align or 0,
			constantText = label, ref = ref or 0, overflow = 1})
		place(id, x, y, w, size, color, op and {op = op} or nil)
	end
	-- A click area with a hover highlight. click: 0 = arg 1, 2 = left half -1 / right half +1
	local function hit(id, event, x, y, w, h, click, op)
		table.insert(skin.image, {id = id, src = "palette", x = 0, y = 0, w = 1, h = 1,
			act = event, click = click or 0})
		place(id, x, y, w, h, {255, 255, 255, 0}, op and {op = op} or nil)
		place("white", x, y, w, h, {c.line[1], c.line[2], c.line[3], 110},
			{mouseRect = {x = 0, y = 0, w = w, h = h}, op = op})
	end
	local function button(id, event, x, y, w, h, label, click, op)
		rect(x, y, w, h, c.field, op)
		hit(id, event, x, y, w, h, click, op)
		if label then
			text(id .. "-text", label, x + w / 2, y + (h - 15) / 2, w - 12, 15, c.text, nil, 1, op)
		end
	end

	rect(0, 0, 1280, 720, c.bg)
	rect(0, 656, 1280, 64, c.panel)
	rect(0, 656, 1280, 1, c.line)
	rect(0, 0, 1280, 56, c.panel)
	rect(0, 56, 1280, 1, c.line)
	rect(24, 678, 4, 22, c.accent)
	text("title", title, 40, 678, 240, 26, c.text, nil, 0, {-3115})
	text("title-shortcut", "ショートカットキー", 40, 678, 300, 26, c.text, nil, 0, {3115})

	view = {-3115} -- key config

	-- Mode: left half = previous, right half = next
	button("mode", 143, 400, 668, 360, 40, nil, 2)
	text("mode-prev", "<", 416, 679, 24, 18, c.accent)
	text("mode-name", nil, 580, 679, 280, 18, c.text, 3100, 1)
	text("mode-next", ">", 720, 679, 24, 18, c.accent)
	text("mode-help", "左側で前のモード / 右側で次のモード", 1256, 681, 400, 13, c.muted, nil, 2)

	-- Assignment list: target, keyboard, controller 1, controller 2, MIDI
	view = {-3115, 900}
	local listX, listW = 24, 832
	local columns = {
		{title = "キーボード", x = 196, field = "keyboard", slot = 0},
		{title = "コントローラー1", x = 362, field = "controller1", slot = 1},
		{title = "コントローラー2", x = 528, field = "controller2", slot = 2, op = 3110},
		{title = "MIDI", x = 694, field = "midi", slot = 3}
	}
	local cellW, rowH = 154, math.floor(512 / rows)
	rect(listX, 70, listW, 572, c.panel)
	text("head-target", "対象", 40, 616, 140, 13, c.muted)
	for i, col in ipairs(columns) do
		text("head-" .. i, col.title, col.x + cellW / 2, 616, cellW, 13, c.muted, nil, 1, col.op and {col.op} or nil)
	end
	rect(listX, 608, listW, 1, c.line)
	-- Build one row in local coordinates. The loader binds it to the visible keys.
	local outer = skin.destination
	table.insert(outer, {id = "key-list", op = view})
	skin.destination = {}
	view = nil
	local function part(id, x, y, w, h, color, when, op, action)
		place(id, x, y, w, h, color, {when = when, op = op, action = action})
	end
	local function field(id, x, w, align, name, op)
		text(id, nil, x, math.floor((rowH-15)/2), w, 15, c.text, 0, align, op)
		skin.text[#skin.text].ref = "$item." .. name
	end
	local function cell(x, y, w, h, action, op)
		part("white", x, y, w, h, {255,255,255,0}, nil, op, action)
		place("white", x, y, w, h, {96,76,65,110}, {op = op, mouseRect = {x=0,y=0,w=w,h=h}})
	end
	part("white", listX, 0, listW, rowH, c.well, "even")
	part("white", listX, 0, listW, rowH, c.field, "selected")
	part("white", listX, 0, listW, rowH, c.wait, "waiting")
	part("white", listX, 0, 4, rowH, c.accent, "selected")
	cell(listX, 0, 166, rowH, "select")
	field("row-label", 40, 148, 0, "name")
	for j, col in ipairs(columns) do
		local op = col.op and {col.op} or nil
		part("white", col.x + 2, 3, cellW - 4, rowH - 6, c.accent, "selected", {3111 + col.slot})
		cell(col.x + 2, 3, cellW - 4, rowH - 6, col.field, op)
		field("cell-text-" .. j, col.x + cellW/2, cellW - 12, 1, col.field, op)
	end
	skin.rowTemplate = {{id = "key-row", destination = skin.destination}}
	skin.list = {{id = "key-list", source = "keyconfig.keys", template = "key-row",
		x = 0, y = 604 - rowH, rowHeight = rowH, visibleRows = rows, scroll = true}}
	skin.destination = outer
	view = {-3115, 900}
	text("list-help", "行をクリックで選択、もう一度で割り当て / セルをクリックでそのデバイスだけ割り当て",
		40, 80, listW - 32, 12, c.muted)

	-- Controller view: click a key to select it, click it again to assign from any device
	view = {-3115, 901}
	rect(listX, 70, listW, 572, c.panel)
	local kc = {white = {222, 210, 198}, black = {24, 19, 17}, ink = {33, 26, 23}, waiting = {214, 96, 74}}
	-- One key. m: mode option (3100-3106), n: key number = row in the mode (1-), see docs/keyconfig-skin.md
	local function key(m, n, x, y, w, h, body, ink, lines, caption)
		local k, id = n - 1, "key-" .. m .. "-" .. n
		rect(x - 4, y - 4, w + 8, h + 8, c.accent, {m, 3400 + k})
		rect(x - 4, y - 4, w + 8, h + 8, kc.waiting, {m, 3500 + k})
		rect(x, y, w, h, body, {m})
		hit(id, 3300 + k, x, y, w, h, 0, {m})
		if caption then text(id .. "-caption", caption, x + w / 2, y + h - 17, w - 6, 11, ink, nil, 1, {m}) end
		if lines > 1 then
			text(id .. "-kb", nil, x + w / 2, y + 22, w - 6, 12, ink, 3400 + k, 1, {m})
			text(id .. "-c1", nil, x + w / 2, y + 6, w - 6, 11, ink, 3500 + k, 1, {m})
		else
			text(id .. "-kb", nil, x + w / 2, y + 8, w - 6, 11, ink, 3400 + k, 1, {m})
		end
	end
	-- Beat keys: odd keys on the lower row (white), even keys raised (black)
	local function keys(m, first, count, x, y, step, w, h, rise)
		for i = 1, count do
			local low = i % 2 == 1
			key(m, first + i - 1, x + (i - 1) * step, low and y or y + rise, w, h,
				low and kc.white or kc.black, low and kc.ink or c.text, 2, tostring(i))
		end
	end
	-- Turntable: forward (upper half) and reverse (lower half)
	local function scratch(m, first, x, y, w, h)
		local size = math.min(w, h)
		local cx, cy = x + w / 2, y + h / 2
		for side = 0, 1 do
			local k = first + side - 1
			local id = "disc-" .. m .. "-" .. first .. "-" .. side
			local function arc(suffix, pad, color, op, event)
				table.insert(skin.shape, {id = id .. suffix, type = "arc", startAngle = side * 180 + 2,
					sweep = 176, color = color, act = event})
				place(id .. suffix, cx - size/2 - pad, cy - size/2 - pad, size + 2*pad, size + 2*pad,
					{255, 255, 255}, {op = op})
			end
			arc("-edge", 4, "#60504A", {m})
			arc("-selected", 4, "rim", {m, 3400 + k})
			arc("-waiting", 4, "#D6604A", {m, 3500 + k})
			arc("-face", 0, "disc", {m}, 3300 + k)
			local labelY = side == 0 and cy + size/2 - 19 or cy - size/2 + 7
			text(id .. "-caption", side == 0 and "F-SCR" or "R-SCR", cx, labelY, size - 24, 11, c.accent, nil, 1, {m})
			local keyY = side == 0 and cy + 9 or cy - 21
			text(id .. "-kb", nil, cx, keyY, size - 14, 11, c.text, 3400 + k, 1, {m})
			text(id .. "-pad", nil, cx, side == 0 and cy + size/2 + 10 or cy - size/2 - 21,
				size, 11, c.muted, 3500 + k, 1, {m})
		end
		place("spindle", cx - 5, cy - 5, 10, 10, {255,255,255}, {op = {m}})
	end
	local function startSelect(m, first)
		key(m, first, 330, 556, 104, 58, c.field, c.text, 2, "START")
		key(m, first + 1, 446, 556, 104, 58, c.field, c.text, 2, "SELECT")
	end
	-- Two octaves C1-B2 (24 keys), then wheel up / down
	local WHITE = {[0] = 0, [2] = 1, [4] = 2, [5] = 3, [7] = 4, [9] = 5, [11] = 6}
	local function piano(m, first, x, y, h, label)
		local ww = 40
		text("piano-label-" .. m .. "-" .. first, label, x, y + h + 8, 60, 13, c.muted, nil, 0, {m})
		key(m, first + 24, x, y + h / 2 + 3, 60, h / 2 - 3, c.field, c.text, 1, "WHEEL+")
		key(m, first + 25, x, y, 60, h / 2 - 3, c.field, c.text, 1, "WHEEL-")
		local px0 = x + 76
		for pass = 1, 2 do
			for octave = 0, 1 do
				local whites = 0
				for s = 0, 11 do
					local n = first + octave * 12 + s
					local white = WHITE[s]
					if white and pass == 1 then
						key(m, n, px0 + (octave * 7 + white) * ww, y, ww - 2, h, kc.white, kc.ink, 2)
					elseif not white and pass == 2 then
						local bh = math.floor(h * 0.6)
						key(m, n, px0 + (octave * 7 + whites) * ww - 14, y + h - bh, 26, bh, kc.black, c.text, 1)
					end
					if white then whites = white + 1 end
				end
			end
		end
	end

	-- 5 KEYS (rows: 1-5 keys, 6-7 scratch, 8-9 START/SELECT)
	scratch(3100, 6, 230, 330, 130, 130)
	keys(3100, 1, 5, 380, 330, 50, 46, 110, 60)
	startSelect(3100, 8)
	-- 7 KEYS (1-7 keys, 8-9 scratch, 10-11)
	scratch(3101, 8, 180, 330, 130, 130)
	keys(3101, 1, 7, 330, 330, 50, 46, 110, 60)
	startSelect(3101, 10)
	-- 9 KEYS (1-9 buttons, 10-11)
	keys(3102, 1, 9, 128, 330, 70, 64, 100, 70)
	startSelect(3102, 10)
	-- 10 KEYS (1P: 1-5 keys, 6-7 scratch / 2P: 8-12 keys, 13-14 scratch / 15-16)
	scratch(3103, 6, 60, 330, 110, 130)
	keys(3103, 1, 5, 186, 330, 50, 46, 110, 60)
	keys(3103, 8, 5, 452, 330, 50, 46, 110, 60)
	scratch(3103, 13, 714, 330, 110, 130)
	startSelect(3103, 15)
	-- 14 KEYS (1P: 1-7 keys, 8-9 scratch / 2P: 10-16 keys, 17-18 scratch / 19-20)
	scratch(3104, 8, 36, 330, 90, 130)
	keys(3104, 1, 7, 136, 330, 42, 38, 110, 60)
	keys(3104, 10, 7, 454, 330, 42, 38, 110, 60)
	scratch(3104, 17, 754, 330, 90, 130)
	startSelect(3104, 19)
	-- 24 KEYS (1-24 C1-B2, 25-26 wheel, 27-28)
	piano(3105, 1, 122, 320, 160, "")
	startSelect(3105, 27)
	-- 24 KEYS DOUBLE (1P: 1-26, 2P: 27-52, 53-54)
	piano(3106, 1, 122, 410, 116, "1P")
	piano(3106, 27, 122, 256, 116, "2P")
	startSelect(3106, 53)

	-- Selected key: assignment per device (LR2 slots 150-153 / texts 40-43)
	rect(listX + 16, 238, listW - 32, 1, c.line)
	text("gk-heading", "選択中のキー", 40, 208, 120, 13, c.muted)
	text("gk-target", nil, 160, 205, 400, 18, c.text, 3101)
	local slots = {"キーボード", "コントローラー1", "コントローラー2", "MIDI"}
	for i = 0, 3 do
		local x, y, w, h = 40 + i * 202, 104, 192, 84
		local op = i == 2 and {3110} or nil
		local waitOp = {3111 + i}
		if i == 2 then table.insert(waitOp, 3110) end
		rect(x - 3, y - 3, w + 6, h + 6, kc.waiting, waitOp)
		rect(x, y, w, h, c.field, op)
		hit("gk-slot-" .. i, 150 + i, x, y, w, h, 0, op)
		text("gk-slot-name-" .. i, slots[i + 1], x + 12, y + h - 24, w - 24, 12, c.muted, nil, 0, op)
		text("gk-slot-value-" .. i, nil, x + w / 2, y + 20, w - 16, 18, c.text, 40 + i, 1, op)
	end
	text("gk-help", "キーをクリックで選択、もう一度で割り当て / 下の欄をクリックでそのデバイスだけ割り当て",
		40, 80, listW - 32, 12, c.muted)

	view = {-3115}

	-- Selected target and status
	local px, pw = 880, 376
	rect(px, 70, pw, 572, c.panel)
	text("target-heading", "選択中", px + 20, 610, 160, 13, c.muted)
	text("position", nil, px + pw - 20, 610, 160, 13, c.muted, 3107, 2)
	text("target", nil, px + 20, 576, pw - 40, 24, c.text, 3101)
	text("device", nil, px + 20, 548, pw - 40, 14, c.muted, 3104)
	text("status", nil, px + 20, 526, pw - 40, 15, c.accent, 3105)
	button("assign", 3101, px + 20, 474, 108, 34, "割り当て")
	button("delete", 3102, px + 134, 474, 108, 34, "削除")
	button("cancel", 3103, px + 248, 474, 108, 34, "取り消し")

	-- Controllers
	rect(px + 20, 456, pw - 40, 1, c.line)
	text("c1-heading", "コントローラー1", px + 20, 430, 200, 13, c.muted)
	text("c1-name", nil, px + 20, 406, pw - 40, 15, c.text, 3102)
	button("c1-next", 3104, px + 20, 364, 164, 32, "次の機器")
	button("c1-press", 3106, px + 192, 364, 164, 32, "押して選択")
	text("c2-heading", "コントローラー2", px + 20, 334, 200, 13, c.muted, nil, 0, {3110})
	text("c2-name", nil, px + 20, 310, pw - 40, 15, c.text, 3103, 0, {3110})
	button("c2-next", 3105, px + 20, 268, 164, 32, "次の機器", 0, {3110})
	button("c2-press", 3107, px + 192, 268, 164, 32, "押して選択", 0, {3110})

	-- Music select input, defaults, shortcuts
	rect(px + 20, 252, pw - 40, 1, c.line)
	text("select-heading", "選曲画面の入力", px + 20, 226, 200, 13, c.muted)
	button("select-input", 3111, px + 20, 184, pw - 40, 32, nil, 2)
	text("select-prev", "<", px + 32, 192, 16, 16, c.accent)
	text("select-value", nil, px + pw / 2, 192, 240, 16, c.text, 3106, 1)
	text("select-next", ">", px + pw - 48, 192, 16, 16, c.accent)
	text("default-heading", "既定値に戻す", px + 20, 158, 200, 13, c.muted)
	button("default-kb", 3108, px + 20, 116, 108, 32, "キーボード")
	button("default-ctrl", 3109, px + 134, 116, 108, 32, "コントローラー")
	button("default-midi", 3110, px + 248, 116, 108, 32, "MIDI")
	button("shortcuts", 3112, px + 20, 80, 164, 28, "ショートカット")
	button("back", 3113, px + 192, 80, 164, 28, "保存して戻る")

	text("footer-keys", "↑↓ 選択   ←→ モード   Enter 割り当て   Del 削除   Esc 保存して戻る", 24, 20, 640, 15, c.text)
	text("footer-device", "1 選曲入力   2/3 機器切替   4/5 押して選択   7/8/9 既定値   0 ショートカット",
		1256, 20, 560, 13, c.muted, nil, 2)

	view = {3115} -- shortcut editor
	text("shortcut-help", "ほかの画面で使うキーボードショートカットを変更します", 400, 681, 600, 14, c.muted)
	rect(listX, 70, listW, 572, c.panel)
	text("sc-head-name", "操作", 40, 616, 360, 13, c.muted)
	text("sc-head-key", "キー", 540, 616, 200, 13, c.muted, nil, 1)
	text("sc-head-scope", "有効な画面", 660, 616, 180, 13, c.muted)
	rect(listX, 608, listW, 1, c.line)
	local scRowH, scTop = 52, 552
	for i = 1, 10 do
		local y = scTop - (i - 1) * scRowH
		local exists, selected = 3159 + i, 3169 + i
		if i % 2 == 0 then rect(listX, y, listW, scRowH, c.well, {exists}) end
		rect(listX, y, listW, scRowH, c.field, {selected})
		rect(listX, y, listW, scRowH, c.wait, {selected, 3116})
		rect(listX, y, 4, scRowH, c.accent, {selected})
		hit("sc-row-" .. i, 3219 + i, listX, y, listW, scRowH, 0, {exists})
		text("sc-name-" .. i, nil, 40, y + 17, 400, 16, c.text, 3209 + i, 0, {exists})
		text("sc-key-" .. i, nil, 540, y + 17, 220, 16, c.accent, 3219 + i, 1, {exists})
		text("sc-scope-" .. i, nil, 660, y + 18, 180, 14, c.muted, 3229 + i, 0, {exists})
	end
	text("sc-list-help", "行をクリックで選択、もう一度でキーを割り当て", 40, 80, listW - 32, 12, c.muted)

	rect(px, 70, pw, 572, c.panel)
	text("sc-target-heading", "選択中", px + 20, 610, 160, 13, c.muted)
	text("sc-position", nil, px + pw - 20, 610, 160, 13, c.muted, 3109, 2)
	text("sc-status", nil, px + 20, 560, pw - 40, 15, c.accent, 3108)
	text("sc-waiting", "Ctrl / Shift / Alt と組み合わせて押せます", px + 20, 532, pw - 40, 13, c.muted, nil, 0, {3116})
	button("sc-prev", 3114, px + 20, 474, 164, 34, "前へ", 1)
	button("sc-next", 3114, px + 192, 474, 164, 34, "次へ", 0)
	button("sc-assign", 3115, px + 20, 420, pw - 40, 40, "キーを割り当て")
	button("sc-disable", 3116, px + 20, 368, 164, 34, "無効にする")
	button("sc-default", 3117, px + 192, 368, 164, 34, "既定に戻す")
	rect(px + 20, 348, pw - 40, 1, c.line)
	button("sc-reset-all", 3118, px + 20, 296, pw - 40, 34, "すべて既定に戻す")
	button("sc-cancel", 3119, px + 20, 80, pw - 40, 34, "取り消し", 0, {3116})
	button("sc-close", 3119, px + 20, 80, pw - 40, 34, "キーコンフィグに戻る", 0, {-3116})

	text("sc-footer-keys", "↑↓ 選択   Enter 割り当て   Del 無効   ← 既定   → すべて既定   Esc 戻る", 24, 20, 760, 15, c.text)
	text("sc-footer-fallback", "キーコンフィグを開く  Ctrl+6（固定）", 1256, 20, 420, 13, c.muted, nil, 2)
	view = nil
	return skin
end

return {
	header = header,
	main = main
}
