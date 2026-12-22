package bms.player.beatoraja.input.controller;

import com.badlogic.gdx.controllers.Controllers;

import java.util.logging.Logger;

/** Chooses the gdx-controllers manager of a {@link ControllerBackend}. */
public final class ControllerManagers {

    private ControllerManagers() {}

    /** Call once, before the first gdx-controllers manager is created. */
    public static void select(ControllerBackend backend) {
        Controllers.preferredManager = switch (backend) {
            case JINPUT -> JInputControllerManager.class.getName();
            case SDL -> SdlControllerManager.class.getName();
            case SDL_RAW -> SdlRawControllerManager.class.getName();
            case SDL_RAW_ASYNC -> SdlRawAsyncControllerManager.class.getName();
            case SDL_ASYNC -> SdlAsyncControllerManager.class.getName();
        };
        Logger.getGlobal().info("Controller backend selected: " + backend + "; restart required to change; no automatic fallback");
    }
}
