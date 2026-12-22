package bms.player.beatoraja.input.controller;

/** Selected once at startup. {@link ControllerManagers} applies it. */
public enum ControllerBackend {
    JINPUT, SDL, SDL_RAW, SDL_RAW_ASYNC, SDL_ASYNC;

    /** Acquisition variants share one persistent binding bank. */
    public ControllerBackend bindingBackend() {
        return switch (this) {
            case SDL_RAW_ASYNC -> SDL_RAW;
            case SDL_ASYNC -> SDL;
            default -> this;
        };
    }
}
