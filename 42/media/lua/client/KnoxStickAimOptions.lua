require "PZAPI/ModOptions"

local options = PZAPI.ModOptions:create("KnoxStickAimPrototype", "Knox Stick Aim")
local movement = options:addComboBox("crosshairMovement", "Crosshair movement",
    "Stepped uses half-tile aim points and smoothing. OldPoint-style follows the stick directly around your feet.")
movement:addItem("Stepped")
movement:addItem("OldPoint-style", true)

local response = options:addSlider("sensitivity", "Right-stick sensitivity", 25, 100, 5, 25,
    "Lower values give finer control near the center of the stick.")
local outward = options:addSlider("outwardSmoothing", "Outward smoothing (ms)", 0, 400, 10, 120,
    "Higher values give outward movement a longer ramp. OldPoint-style eases along the current stick direction.")
local turn = options:addSlider("turnSmoothing", "Turn smoothing (ms)", 50, 600, 10, 230,
    "Stepped movement. Higher values make big changes of direction more gradual.")
local returnTime = options:addSlider("returnSmoothing", "Return smoothing (ms)", 100, 900, 20, 340,
    "Stepped movement. Higher values ease the crosshair back toward your character more slowly.")
local sweep = options:addSlider("sweepLimit", "Maximum sweep speed", 30, 250, 5, 85,
    "Stepped movement. Lower this percentage of screen height per second to limit travel speed.")
local assist = options:addSlider("assist", "Aim assist strength", 0, 85, 5, 55,
    "Gently pulls the crosshair toward visible zombies when you aim near them. Set to 0 for manual aim.")
local headBias = options:addTickBox("headBias", "Assist toward the head", false,
    "Soft assist and L3 lock follow the animated head. Turn off for torso aim. Shots use the game's normal ballistics.")
local scale = options:addSlider("crosshairSize", "Crosshair size", 75, 175, 5, 100)
local hitMarker = options:addTickBox("hitMarker", "Show hit marker", true)

local function apply()
    if KnoxStickAim then
        KnoxStickAim.configure(response:getValue(), assist:getValue(), headBias:getValue(),
            scale:getValue(), hitMarker:getValue())
        KnoxStickAim.configureMotion(outward:getValue(), turn:getValue(), returnTime:getValue(), sweep:getValue())
        KnoxStickAim.setDirectMovement(tonumber(movement:getValue()) == 2)
    end
end

options.apply = apply
Events.OnGameStart.Add(apply)
Events.OnHitZombie.Add(function(zombie, attacker, bodyPart, weapon)
    if KnoxStickAim then KnoxStickAim.onHit(attacker, weapon) end
end)
