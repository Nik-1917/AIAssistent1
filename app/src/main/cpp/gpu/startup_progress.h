#pragma once

// Wire values shared with modelLoadStage() in AutomaticLlamaBridge.kt.
enum class StartupStage : int {
    model = 1, context = 2, verifying = 3,
    loading_cache = 4, creating_cache = 5, saving_cache = 6,
};

// Non-owning, valid only during the synchronous load, including its first checkpoint.
struct StartupProgress {
    void * user = nullptr;
    void (*emit)(void *, StartupStage) noexcept = nullptr;
    void operator()(StartupStage stage) const noexcept { if (emit) emit(user, stage); }
};
