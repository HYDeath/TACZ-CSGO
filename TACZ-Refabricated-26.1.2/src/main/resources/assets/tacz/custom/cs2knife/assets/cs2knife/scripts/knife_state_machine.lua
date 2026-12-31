-- A knife that is a gun: everything as the default gun, but two attacks that look different.
-- Left click: two slashes in turn (melee_1, melee_2). Right click: the stab (melee_3).
local default = require("tacz_default_state_machine")
local STATIC_TRACK_LINE = default.STATIC_TRACK_LINE
local MAIN_TRACK = default.MAIN_TRACK

local idle_state = setmetatable({}, {__index = default.main_track_states.idle})
local slash = 0

local function strike(this, context, name)
    -- The blade lands 0.1 s after the click, so there is hardly time to blend in.
    context:runAnimation(name, context:getTrack(STATIC_TRACK_LINE, MAIN_TRACK), false, PLAY_ONCE_STOP, 0.04)
    return this.main_track_states.idle
end

function idle_state.transition(this, context, input)
    if (input == "attack_left") then
        slash = slash % 2 + 1
        return strike(this, context, "melee_" .. tostring(slash))
    elseif (input == "attack_right") then
        return strike(this, context, "melee_3")
    end
    return default.main_track_states.idle.transition(this, context, input)
end

local M = setmetatable({
    main_track_states = setmetatable({idle = idle_state}, {__index = default.main_track_states})
}, {__index = default})

function M:initialize(context)
    default.initialize(self, context)
end

function M:states()
    return default.states(self)
end

return M
