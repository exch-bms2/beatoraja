-- beatoraja default 24KEYS / 24KEYS DOUBLE play skin (1920x1080)
-- Piano-style lanes: white keys are full columns, black keys sit on the boundary between two white keys.
-- Lanes and keyboard on the left; BGA, title, score graph and score on the right; gauge under the keyboard.
-- Colours follow the Mocha-Repository dark theme.

local C = {
	card = {45, 36, 32},
	raised = {59, 47, 41},
	border = {96, 76, 65},
	text = {244, 232, 222},
	muted = {203, 185, 171},
	dim = {143, 123, 110},
	caramel = {233, 185, 143},
	light = {255, 219, 185},
	teal = {131, 209, 195},
	scratch = {217, 138, 92},
	scratch_lane = {51, 38, 31},
	black_lane = {20, 15, 13},
	poor = {192, 86, 63},
}

-- semitone positions of the black keys within an octave (0 = C)
local BLACK = {[1] = true, [3] = true, [6] = true, [8] = true, [10] = true}

-- y (bottom origin) and heights shared by both layouts
local LANE_Y = 224
local LANE_H = 856
local JUDGE_LINE_Y = 220
local CAP_W_Y, CAP_W_H = 106, 110
local CAP_B_Y, CAP_B_H = 146, 70

local function header(double)
	return {
		type = double and 17 or 16,
		name = double and "beatoraja default 24 DOUBLE (piano)" or "beatoraja default 24 (piano)",
		w = 1920,
		h = 1080,
		playstart = 1000,
		scene = 3600000,
		input = 500,
		close = 1500,
		fadeout = 1000,
		property = {
			{name = "Judge Detail", item = {
				{name = "Off", op = 910},
				{name = "FAST/SLOW", op = 911},
				{name = "+-ms", op = 912}
			}}
		},
		filepath = {
			{name = "Background", path = "background/*.png"},
			{name = "Lanecover", path = "lanecover/*.png"}
		},
		offset = {
			{name = "Laser Offset", id = 40, x = false, y = false, w = false, h = true, r = false, a = true},
			{name = "Bomb Offset", id = 41, x = true, y = true, w = true, h = true, r = false, a = true}
		}
	}
end

-- timer / value ids for player p (0 or 1) and lane key k (1-24 keys, 25-26 scratch)
local function key_id(small, big, p, k)
	if k < 10 then
		return small + k + p * 10
	end
	return big + k - 10 + p * 100
end
local function timer_key_on(p, k) return key_id(100, 1410, p, k) end
local function timer_bomb(p, k) return key_id(50, 1010, p, k) end
local function timer_hold(p, k) return key_id(70, 1210, p, k) end
local function value_judge(p, k) return key_id(500, 1510, p, k) end

local function layout(double)
	local g = {double = double}
	if double then
		g.W, g.B, g.S = 44, 26, 56
		g.sides = {
			{keyX = 96, scrX = 40, octaves = {"C2", "C3"}, tag = "1P"},
			{keyX = 744, scrX = 1360, octaves = {"C4", "C5"}, tag = "2P"}
		}
	else
		g.W, g.B, g.S = 64, 36, 80
		g.sides = {
			{keyX = 120, scrX = 40, octaves = {"C3", "C4"}, tag = "SCR"}
		}
	end
	g.lanes = {}
	for p, side in ipairs(g.sides) do
		local whites = 0
		side.keys = {}
		for i = 1, 24 do
			local lane
			if BLACK[(i - 1) % 12] then
				lane = {x = side.keyX + whites * g.W - g.B / 2, w = g.B, kind = "b"}
			else
				lane = {x = side.keyX + whites * g.W, w = g.W, kind = "w"}
				whites = whites + 1
			end
			lane.player, lane.key = p - 1, i
			side.keys[i] = lane
			g.lanes[(p - 1) * 26 + i] = lane
		end
		for i = 25, 26 do
			g.lanes[(p - 1) * 26 + i] = {x = side.scrX, w = g.S, kind = "s", player = p - 1, key = i}
		end
		local keys_right = side.keyX + whites * g.W
		side.left = math.min(side.scrX, side.keyX)
		side.right = math.max(side.scrX + g.S, keys_right)
		side.center = side.keyX + (keys_right - side.keyX) / 2
	end
	g.lanes_left = g.sides[1].left
	g.lanes_right = g.sides[#g.sides].right
	return g
end

local function main(double)
	local g = layout(double)
	local skin = {}
	for k, v in pairs(header(double)) do
		skin[k] = v
	end

	local judge_detail_fastslow = 911
	local judge_detail_ms = 912

	skin.source = {
		{id = 0, path = "parts.png"},
		{id = 1, path = "background/*.png"},
		{id = 2, path = "judge.png"},
		{id = 3, path = "num.png"},
		{id = 4, path = "../bomb.png"},
		{id = 5, path = "lanecover/*.png"}
	}
	skin.font = {
		{id = 0, path = "../VL-Gothic-Regular.ttf"}
	}

	skin.image = {
		{id = "px", src = 0, x = 0, y = 0, w = 8, h = 8},
		{id = "background", src = 1, x = 0, y = 0, w = 1920, h = 1080},
		{id = "beam", src = 0, x = 200, y = 0, w = 64, h = 256},
		{id = "beam-pg", src = 0, x = 264, y = 0, w = 64, h = 256},
		{id = "cap-w", src = 0, x = 0, y = 300, w = 64, h = 110},
		{id = "cap-w-on", src = 0, x = 64, y = 300, w = 64, h = 110},
		{id = "cap-b", src = 0, x = 128, y = 300, w = 36, h = 70},
		{id = "cap-b-on", src = 0, x = 164, y = 300, w = 36, h = 70},
		{id = "cap-s", src = 0, x = 200, y = 300, w = 80, h = 110},
		{id = "cap-s-on", src = 0, x = 280, y = 300, w = 80, h = 110},
		{id = "gauge-1", src = 0, x = 0, y = 420, w = 16, h = 24},
		{id = "gauge-2", src = 0, x = 16, y = 420, w = 16, h = 24},
		{id = "gauge-3", src = 0, x = 32, y = 420, w = 16, h = 24},
		{id = "gauge-4", src = 0, x = 48, y = 420, w = 16, h = 24},
		{id = "judge-pg", src = 2, x = 77, y = 0, w = 165, h = 128, divy = 2, cycle = 100},
		{id = "judge-gr", src = 2, x = 90, y = 128, w = 139, h = 64},
		{id = "judge-gd", src = 2, x = 103, y = 192, w = 113, h = 64},
		{id = "judge-bd", src = 2, x = 118, y = 256, w = 83, h = 64},
		{id = "judge-pr", src = 2, x = 104, y = 320, w = 112, h = 64}
	}
	-- note parts: one image per lane kind (w: white key, b: black key, s: scratch)
	local kind_x = {w = {0, 64}, b = {64, 36}, s = {100, 80}}
	local function part(name, y, h)
		for kind, xw in pairs(kind_x) do
			table.insert(skin.image, {id = name.."-"..kind, src = 0, x = xw[1], y = y, w = xw[2], h = h})
		end
	end
	part("note", 16, 14)
	part("lnb", 32, 1)
	part("lna", 34, 1)
	part("hcnb", 36, 1)
	part("hcna", 38, 1)
	part("hcnd", 40, 1)
	part("hcnr", 42, 1)
	part("mine", 48, 8)

	-- bombs (shared bomb.png of the default skin) and key beams per lane
	local function lane_name(lane)
		return lane.player.."-"..lane.key
	end
	skin.imageset = {}
	for _, lane in ipairs(g.lanes) do
		local n = lane_name(lane)
		local p, k = lane.player, lane.key
		table.insert(skin.image, {id = "bomb1-"..n, src = 4, x = 0, y = 0, w = 1810, h = 192, divx = 10, timer = timer_bomb(p, k), cycle = 160})
		table.insert(skin.image, {id = "bomb2-"..n, src = 4, x = 0, y = 576, w = 1810, h = 192, divx = 10, timer = timer_bomb(p, k), cycle = 160})
		table.insert(skin.image, {id = "bomb3-"..n, src = 4, x = 0, y = 192, w = 1810, h = 192, divx = 10, timer = timer_bomb(p, k), cycle = 160})
		table.insert(skin.image, {id = "hold-"..n, src = 4, x = 0, y = 384, w = 1810, h = 192, divx = 10, timer = timer_hold(p, k), cycle = 160})
		table.insert(skin.imageset, {id = "bomb-"..n, ref = value_judge(p, k), images = {"bomb1-"..n, "bomb2-"..n, "bomb1-"..n, "bomb3-"..n}})
		table.insert(skin.imageset, {id = "keybeam-"..n, ref = value_judge(p, k), images = {"beam", "beam-pg"}})
	end

	-- numbers: num.png has 12 x 2 cells of 30x40 (0-9, blank, sign; '+' row then '-' row)
	skin.value = {}
	local function number(id, ref, digit, opts)
		local v = {id = id, src = 3, x = 0, y = 0, w = 300, h = 40, divx = 10, digit = digit, ref = ref}
		if opts then
			for k, val in pairs(opts) do
				v[k] = val
			end
		end
		table.insert(skin.value, v)
	end
	local function signed_number(id, ref, digit)
		table.insert(skin.value, {id = id, src = 3, x = 0, y = 0, w = 360, h = 80, divx = 12, divy = 2, digit = digit, ref = ref})
	end
	-- judge combo numbers (one per judge so each can take the judge colour)
	for _, j in ipairs({"pg", "gr", "gd", "bd", "pr", "ms"}) do
		number("judgen-"..j, 75, 6)
	end
	number("exscore", 71, 5)
	number("score-now", 71, 5)
	number("score-best", 150, 5)
	number("score-target", 121, 5)
	number("rate", 102, 3)
	number("rate-afterdot", 103, 2, {padding = 1})
	signed_number("diff-best", 152, 5)
	number("count-pg", 110, 4)
	number("count-gr", 111, 4)
	number("count-gd", 112, 4)
	number("count-bd", 113, 4)
	number("count-pr", 426, 4)
	number("count-maxcombo", 75, 4)
	number("count-fast", 423, 4)
	number("count-slow", 424, 4)
	number("bpm", 160, 3)
	number("hispeed", 310, 2)
	number("hispeed-afterdot", 311, 2, {padding = 1})
	number("timeleft-min", 163, 2)
	number("timeleft-sec", 164, 2, {padding = 1})
	number("gauge-value", 107, 3)
	number("lanecover", 14, 3)
	number("duration", 312, 4)
	signed_number("judge-ms-1", 525, 4)
	signed_number("judge-ms-2", 526, 4)

	-- constant labels (TTF), coloured by their destinations
	skin.text = {
		{id = "title", font = 0, size = 34, align = 0, ref = 12, overflow = 1},
		{id = "artist", font = 0, size = 18, align = double and 0 or 2, ref = 16, overflow = 1},
		{id = "genre", font = 0, size = 16, align = 0, ref = 13, overflow = 1}
	}
	local label_count = 0
	local function label(str, size, align)
		label_count = label_count + 1
		local id = "label-"..label_count
		table.insert(skin.text, {id = id, font = 0, size = size, align = align or 0, constantText = str})
		return id
	end

	skin.graph = {
		{id = "graph-now", src = 0, x = 0, y = 0, w = 8, h = 8, angle = 0, type = 110},
		{id = "graph-best", src = 0, x = 0, y = 0, w = 8, h = 8, angle = 0, type = 113},
		{id = "graph-target", src = 0, x = 0, y = 0, w = 8, h = 8, angle = 0, type = 115},
		{id = "music-progress", src = 0, x = 0, y = 0, w = 8, h = 8, angle = 0, type = 101},
		{id = "load-progress", src = 0, x = 0, y = 0, w = 8, h = 8, angle = 0, type = 102}
	}
	skin.slider = {
		{id = "lanecover-1", src = 5, x = 0, y = 0, w = 512, h = 856, angle = 2, range = LANE_H, type = 4}
	}
	skin.hiddenCover = {
		{id = "hidden-cover", src = 5, x = 0, y = 0, w = 512, h = 856, disapearLine = LANE_Y, isDisapearLineLinkLift = true}
	}
	if double then
		table.insert(skin.slider, {id = "lanecover-2", src = 5, x = 0, y = 0, w = 512, h = 856, angle = 2, range = LANE_H, type = 5})
	end

	-- notes
	local function per_lane(prefix)
		local t = {}
		for i, lane in ipairs(g.lanes) do
			t[i] = prefix.."-"..lane.kind
		end
		return t
	end
	skin.note = {
		id = "notes",
		note = per_lane("note"),
		lnstart = per_lane("note"),
		lnend = per_lane("note"),
		lnbody = per_lane("lnb"),
		lnactive = per_lane("lna"),
		hcnstart = per_lane("note"),
		hcnend = per_lane("note"),
		hcnbody = per_lane("hcnb"),
		hcnactive = per_lane("hcna"),
		hcndamage = per_lane("hcnd"),
		hcnreactive = per_lane("hcnr"),
		mine = per_lane("mine"),
		hidden = {},
		processed = {},
		dst = {},
		group = {},
		time = {},
		bpm = {},
		stop = {}
	}
	for i, lane in ipairs(g.lanes) do
		skin.note.dst[i] = {x = lane.x, y = LANE_Y, w = lane.w, h = LANE_H}
	end
	for _, side in ipairs(g.sides) do
		local w = side.right - side.left
		table.insert(skin.note.group, {id = "px", offset = 30, dst = {{x = side.left, y = LANE_Y, w = w, h = 1, r = 96, g = 76, b = 65}}})
		table.insert(skin.note.time, {id = "px", offset = 30, dst = {{x = side.left, y = LANE_Y, w = w, h = 1, r = 131, g = 209, b = 195}}})
		table.insert(skin.note.bpm, {id = "px", offset = 30, dst = {{x = side.left, y = LANE_Y, w = w, h = 2, r = 233, g = 185, b = 143}}})
		table.insert(skin.note.stop, {id = "px", offset = 30, dst = {{x = side.left, y = LANE_Y, w = w, h = 2, r = 217, g = 138, b = 92}}})
	end

	skin.gauge = {
		id = "gauge",
		nodes = {"gauge-1", "gauge-2", "gauge-3", "gauge-4"}
	}

	-- judges: word with the combo count beside it; shift centres the pair
	local judge_colors = {pg = C.teal, gr = C.caramel, gd = C.text, bd = C.scratch, pr = C.poor, ms = C.poor}
	local judge_words = {pg = {"judge-pg", 165}, gr = {"judge-gr", 139}, gd = {"judge-gd", 113}, bd = {"judge-bd", 83}, pr = {"judge-pr", 112}, ms = {"judge-pr", 112}}
	local judge_scale = double and 0.8 or 1
	local judge_y = LANE_Y + 290
	skin.judge = {}
	for index, side in ipairs(g.sides) do
		local timer = index == 1 and 46 or 47
		local images, numbers = {}, {}
		for _, j in ipairs({"pg", "gr", "gd", "bd", "pr", "ms"}) do
			local word, width = judge_words[j][1], judge_words[j][2] * judge_scale
			local col = judge_colors[j]
			table.insert(images, {id = word, loop = -1, timer = timer, offsets = {3, 32}, dst = {
				{time = 0, x = side.center - width / 2, y = judge_y, w = width, h = 64 * judge_scale, r = col[1], g = col[2], b = col[3]},
				{time = 500}
			}})
			table.insert(numbers, {id = "judgen-"..j, loop = -1, timer = timer, dst = {
				{time = 0, x = width + 14 * judge_scale, y = 8 * judge_scale, w = 36 * judge_scale, h = 48 * judge_scale, r = col[1], g = col[2], b = col[3]},
				{time = 500}
			}})
		end
		table.insert(skin.judge, {id = "judge-"..index, index = index - 1, images = images, numbers = numbers, shift = true})
	end

	skin.bga = {id = "bga"}

	---------------------------------------------------------------- destinations
	local D = {}
	skin.destination = D
	local function add(t)
		table.insert(D, t)
		return t
	end
	local function rect(x, y, w, h, col, extra)
		local d = {id = "px", dst = {{x = x, y = y, w = w, h = h, r = col[1], g = col[2], b = col[3], a = col[4] or 255}}}
		if extra then
			for k, v in pairs(extra) do
				d[k] = v
			end
		end
		return add(d)
	end
	local function text(str, x, y, size, col, align, extra)
		local d = {id = label(str, size, align), dst = {{x = x, y = y, w = 600, h = size, r = col[1], g = col[2], b = col[3]}}}
		if extra then
			for k, v in pairs(extra) do
				d[k] = v
			end
		end
		return add(d)
	end
	local function value(id, x, y, w, h, col, extra)
		local d = {id = id, dst = {{x = x, y = y, w = w, h = h, r = col[1], g = col[2], b = col[3]}}}
		if extra then
			for k, v in pairs(extra) do
				d[k] = v
			end
		end
		return add(d)
	end

	add({id = "background", dst = {{x = 0, y = 0, w = 1920, h = 1080}}})

	-- lanes: scratch lane, white key columns, then darker strips for the black keys
	for _, lane in ipairs(g.lanes) do
		if lane.kind == "s" and lane.key == 25 then
			rect(lane.x, LANE_Y, lane.w, LANE_H, C.scratch_lane)
		elseif lane.kind == "w" then
			rect(lane.x, LANE_Y, lane.w, LANE_H, C.card)
			rect(lane.x, LANE_Y, 1, LANE_H, C.raised)
		end
	end
	for _, lane in ipairs(g.lanes) do
		if lane.kind == "b" then
			rect(lane.x, LANE_Y, lane.w, LANE_H, {20, 15, 13, 179})
		end
	end
	-- octave (C) markers
	for _, side in ipairs(g.sides) do
		for _, i in ipairs({1, 13}) do
			rect(side.keys[i].x - 1, LANE_Y, 2, LANE_H, C.caramel, {a = 200})
		end
	end

	-- key beams (white keys first so black-key beams draw on top)
	local function beams(kind_filter)
		for _, lane in ipairs(g.lanes) do
			if (lane.kind == "b") == kind_filter then
				local col = lane.kind == "b" and C.teal or (lane.kind == "s" and C.scratch or C.text)
				add({id = "keybeam-"..lane_name(lane), timer = timer_key_on(lane.player, lane.key), loop = 100, offsets = {3, 40}, dst = {
					{time = 0, x = lane.x + lane.w / 4, y = LANE_Y, w = lane.w / 2, h = 420, r = col[1], g = col[2], b = col[3]},
					{time = 100, x = lane.x, w = lane.w}
				}})
			end
		end
	end
	beams(false)
	beams(true)

	-- judge line
	for _, side in ipairs(g.sides) do
		rect(side.left, JUDGE_LINE_Y, side.right - side.left, 4, C.light, {offset = 3})
	end

	add({id = "notes", offset = 30})

	-- bombs and holds
	for _, lane in ipairs(g.lanes) do
		local n = lane_name(lane)
		local cx = lane.x + lane.w / 2
		add({id = "bomb-"..n, timer = timer_bomb(lane.player, lane.key), blend = 2, loop = -1, offsets = {3, 41}, dst = {
			{time = 0, x = cx - 90, y = LANE_Y - 96, w = 180, h = 192},
			{time = 160}
		}})
		add({id = "hold-"..n, timer = timer_hold(lane.player, lane.key), blend = 2, offsets = {3, 41}, dst = {
			{time = 0, x = cx - 90, y = LANE_Y - 96, w = 180, h = 192}
		}})
	end

	-- judges and judge detail
	add({id = "judge-1"})
	if double then
		add({id = "judge-2"})
	end
	for index, side in ipairs(g.sides) do
		local timer = index == 1 and 46 or 47
		local early = index == 1 and 1242 or 1262
		local late = index == 1 and 1243 or 1263
		local y = judge_y + 64 * judge_scale + 10
		local fast = text("FAST", side.center, y, 18, C.teal, 1, {timer = timer, loop = -1, op = {judge_detail_fastslow, early}, offsets = {3, 33}})
		local slow = text("SLOW", side.center, y, 18, C.scratch, 1, {timer = timer, loop = -1, op = {judge_detail_fastslow, late}, offsets = {3, 33}})
		local ms = value("judge-ms-"..index, side.center - 40, y, 16, 22, C.muted, {timer = timer, loop = -1, op = {judge_detail_ms}, offsets = {3, 33}})
		for _, d in ipairs({fast, slow, ms}) do
			table.insert(d.dst, {time = 500})
		end
	end

	-- covers
	if double then
		for index, side in ipairs(g.sides) do
			add({id = "hidden-cover", dst = {{x = side.left, y = LANE_Y - LANE_H, w = side.right - side.left, h = LANE_H}}})
			add({id = "lanecover-"..index, dst = {{x = side.left, y = 1080, w = side.right - side.left, h = LANE_H}}})
		end
	else
		local side = g.sides[1]
		add({id = "hidden-cover", dst = {{x = side.left, y = LANE_Y - LANE_H, w = side.right - side.left, h = LANE_H}}})
		add({id = "lanecover-1", dst = {{x = side.left, y = 1080, w = side.right - side.left, h = LANE_H}}})
	end
	value("lanecover", g.sides[1].left + 8, 1040, 14, 20, C.muted, {op = {270}, offset = 4})
	value("duration", g.sides[1].left + 60, 1040, 14, 20, C.teal, {op = {270}, offset = 4})

	-- key caps: white and scratch caps, then black caps on top; pressed caps follow the key-on timers
	local function caps(kind_filter)
		for _, lane in ipairs(g.lanes) do
			if (lane.kind == "b") == kind_filter and not (lane.kind == "s" and lane.key == 26) then
				local on = timer_key_on(lane.player, lane.key)
				if lane.kind == "b" then
					add({id = "cap-b", dst = {{x = lane.x, y = CAP_B_Y, w = lane.w, h = CAP_B_H}}})
					add({id = "cap-b-on", timer = on, dst = {{x = lane.x, y = CAP_B_Y, w = lane.w, h = CAP_B_H}}})
				else
					local name = lane.kind == "s" and "cap-s" or "cap-w"
					local x = lane.kind == "s" and lane.x + 2 or lane.x
					local w = lane.kind == "s" and lane.w - 4 or lane.w
					add({id = name, dst = {{x = x, y = CAP_W_Y, w = w, h = CAP_W_H}}})
					add({id = name.."-on", timer = on, dst = {{x = x, y = CAP_W_Y, w = w, h = CAP_W_H}}})
					if lane.kind == "s" then
						-- scratch has two inputs (25 / 26); light the cap for the second one too
						add({id = name.."-on", timer = timer_key_on(lane.player, 26), dst = {{x = x, y = CAP_W_Y, w = w, h = CAP_W_H}}})
					end
				end
			end
		end
	end
	caps(false)
	caps(true)
	for _, side in ipairs(g.sides) do
		text(side.tag, side.scrX + g.S / 2, 84, 14, C.muted, 1)
		text(side.octaves[1], side.keys[1].x + 6, 84, 14, C.caramel)
		text(side.octaves[2], side.keys[13].x + 6, 84, 14, C.caramel)
	end

	-- gauge under the keyboard
	local gauge_x = g.lanes_left + 80
	local gauge_w = double and 1200 or 800
	text("GROOVE", g.lanes_left, 52, 13, C.muted)
	add({id = "gauge", dst = {{time = 0, x = gauge_x, y = 48, w = gauge_w, h = 24}}})
	value("gauge-value", gauge_x + gauge_w + 14, 50, 15, 20, C.text)
	text("%", gauge_x + gauge_w + 62, 50, 20, C.text)

	---------------------------------------------------------------- right column
	local col = {}
	if double then
		col = {x = 1456, w = 424, bga_y = 801, bga_h = 239}
	else
		col = {x = 1080, w = 800, bga_y = 590, bga_h = 450}
	end
	local cx, cw = col.x, col.w
	rect(cx, col.bga_y, cw, col.bga_h, C.card)
	add({id = "bga", offset = 43, dst = {{time = 0, x = cx + 1, y = col.bga_y + 1, w = cw - 2, h = col.bga_h - 2}}})
	rect(cx, col.bga_y, cw, 1, C.raised)
	rect(cx, col.bga_y + col.bga_h - 1, cw, 1, C.raised)
	rect(cx, col.bga_y, 1, col.bga_h, C.raised)
	rect(cx + cw - 1, col.bga_y, 1, col.bga_h, C.raised)

	local badge = double and "24KEYS DOUBLE" or "24KEYS"
	local graph_top, label_w
	if double then
		-- badge, title and artist stacked
		rect(cx, 757, 128, 24, C.border)
		rect(cx + 1, 758, 126, 22, {33, 26, 23})
		text(badge, cx + 64, 761, 13, C.text, 1)
		add({id = "title", dst = {{time = 0, x = cx, y = 717, w = cw, h = 30, r = 244, g = 232, b = 222}}})
		add({id = "artist", dst = {{time = 0, x = cx, y = 692, w = cw, h = 16, r = 203, g = 185, b = 171}}})
		rect(cx, 680, cw, 1, C.raised)
		graph_top = 640
		label_w = 60
	else
		rect(cx, 533, 82, 26, C.border)
		rect(cx + 1, 534, 80, 24, {33, 26, 23})
		text(badge, cx + 41, 538, 14, C.text, 1)
		add({id = "title", dst = {{time = 0, x = cx + 100, y = 528, w = 440, h = 34, r = 244, g = 232, b = 222}}})
		add({id = "artist", dst = {{time = 0, x = cx + cw, y = 532, w = 240, h = 18, r = 203, g = 185, b = 171}}})
		rect(cx, 508, cw, 1, C.raised)
		graph_top = 463
		label_w = 64
	end

	-- score graph: horizontal bars NOW / BEST / TARGET with the score on the right
	local bar_h = double and 20 or 22
	local bar_pitch = bar_h + 10
	local bar_x = cx + label_w + 12
	local bar_w = cw - (label_w + 12) * 2
	local graph_rows = {
		{"NOW", "graph-now", "score-now", C.teal},
		{"BEST", "graph-best", "score-best", C.caramel},
		{"TARGET", "graph-target", "score-target", C.dim}
	}
	for r, row in ipairs(graph_rows) do
		local y = graph_top - (r - 1) * bar_pitch
		text(row[1], cx, y + 4, 13, C.muted)
		rect(bar_x, y, bar_w, bar_h, C.card)
		add({id = row[2], dst = {{x = bar_x, y = y, w = bar_w, h = bar_h, r = row[4][1], g = row[4][2], b = row[4][3]}}})
		value(row[3], cx + cw - 65, y + 2, 13, 18, C.text)
	end

	-- EX score, rate and difference to the best
	local score_top = graph_top - 3 * bar_pitch - 14
	local ex_h = double and 60 or 64
	text("EX SCORE", cx, score_top - 16, 14, C.muted)
	value("exscore", cx, score_top - 20 - ex_h, ex_h * 0.75, ex_h, C.text)
	local rate_y = score_top - 20 - ex_h - 28
	value("rate", cx, rate_y, 15, 20, C.muted)
	text(".", cx + 46, rate_y, 20, C.muted)
	value("rate-afterdot", cx + 53, rate_y, 15, 20, C.muted)
	text("%", cx + 84, rate_y, 20, C.muted)
	text("BEST", cx + 118, rate_y, 18, C.caramel)
	value("diff-best", cx + 162, rate_y, 15, 20, C.caramel)

	-- judge counts
	local counts = {
		{"PGREAT", "count-pg", C.muted},
		{"GREAT", "count-gr", C.muted},
		{"GOOD", "count-gd", C.muted},
		{"BAD", "count-bd", C.muted},
		{"POOR", "count-pr", C.muted},
		{"MAX COMBO", "count-maxcombo", C.muted},
		{"FAST", "count-fast", C.teal},
		{"SLOW", "count-slow", C.scratch}
	}
	if double then
		-- two columns, label on the left and the number right-aligned
		local top = rate_y - 22
		local col_w = (cw - 28) / 2
		for i, c in ipairs(counts) do
			local column = (i - 1) % 2
			local row = math.floor((i - 1) / 2)
			local x = cx + column * (col_w + 28)
			local y = top - row * 32 - 24
			text(c[1], x, y + 3, 13, c[3])
			value(c[2], x + col_w - 64, y, 16, 22, C.text)
		end
		local info_y = top - 4 * 32 - 40
		text("BPM", cx, info_y + 3, 13, C.muted)
		value("bpm", cx + 34, info_y, 15, 20, C.text)
		text("HI-SPEED", cx + 110, info_y + 3, 13, C.muted)
		value("hispeed", cx + 176, info_y, 15, 20, C.text)
		text(".", cx + 206, info_y, 20, C.text)
		value("hispeed-afterdot", cx + 213, info_y, 15, 20, C.text)
		local bar_y = info_y - 30
		rect(cx, bar_y, cw - 80, 6, C.raised)
		add({id = "music-progress", dst = {{x = cx, y = bar_y, w = cw - 80, h = 6, r = 203, g = 185, b = 171}}})
		value("timeleft-min", cx + cw - 66, bar_y - 6, 13, 18, C.muted)
		text(":", cx + cw - 38, bar_y - 6, 18, C.muted)
		value("timeleft-sec", cx + cw - 30, bar_y - 6, 13, 18, C.muted)
	else
		-- 4 x 2 grid to the right of the EX score
		local grid_x = cx + 282
		local col_w = (cw - 282) / 4
		for i, c in ipairs(counts) do
			local column = (i - 1) % 4
			local row = math.floor((i - 1) / 4)
			local x = grid_x + column * col_w
			local y = score_top - row * 58
			text(c[1], x, y - 16, 13, c[3])
			value(c[2], x, y - 44, 18, 24, C.text)
		end
		local info_y = rate_y - 50
		text("BPM", cx, info_y + 3, 14, C.muted)
		value("bpm", cx + 38, info_y, 15, 20, C.text)
		text("HI-SPEED", cx + 120, info_y + 3, 14, C.muted)
		value("hispeed", cx + 192, info_y, 15, 20, C.text)
		text(".", cx + 222, info_y, 20, C.text)
		value("hispeed-afterdot", cx + 229, info_y, 15, 20, C.text)
		rect(cx + 300, info_y + 7, cw - 400, 6, C.raised)
		add({id = "music-progress", dst = {{x = cx + 300, y = info_y + 7, w = cw - 400, h = 6, r = 203, g = 185, b = 171}}})
		value("timeleft-min", cx + cw - 70, info_y, 15, 20, C.muted)
		text(":", cx + cw - 38, info_y, 20, C.muted)
		value("timeleft-sec", cx + cw - 30, info_y, 15, 20, C.muted)
	end

	---------------------------------------------------------------- start / end
	add({id = "load-progress", loop = 0, op = {80}, dst = {
		{time = 0, x = g.lanes_left, y = 640, w = g.lanes_right - g.lanes_left, h = 4, r = 233, g = 185, b = 143}
	}})
	local ready = text("READY", (g.lanes_left + g.lanes_right) / 2, 600, 56, C.caramel, 1, {loop = -1, timer = 40})
	ready.dst[1].a = 0
	table.insert(ready.dst, {time = 300, a = 255})
	table.insert(ready.dst, {time = 1000})
	-- failed: shutters close over the screen
	add({id = "px", loop = 700, timer = 3, dst = {
		{time = 0, x = 0, y = 1080, w = 1920, h = 540, r = 33, g = 26, b = 23},
		{time = 500, y = 540},
		{time = 600, y = 580},
		{time = 700, y = 540}
	}})
	add({id = "px", loop = 700, timer = 3, dst = {
		{time = 0, x = 0, y = -540, w = 1920, h = 540, r = 33, g = 26, b = 23},
		{time = 500, y = 0},
		{time = 600, y = -40},
		{time = 700, y = 0}
	}})
	text("FAILED", 960, 520, 56, C.scratch, 1, {loop = 700, timer = 3})
	-- fade out
	add({id = "px", loop = 500, timer = 2, dst = {
		{time = 0, x = 0, y = 0, w = 1920, h = 1080, a = 0, r = 0, g = 0, b = 0},
		{time = 500, a = 255}
	}})

	return skin
end

return {
	header = header,
	main = main
}
