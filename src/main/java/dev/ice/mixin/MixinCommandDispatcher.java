package dev.ice.mixin;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.ice.features.TabAutocomplete;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** Tab Autocomplete (like SkyHanni's MixinCommandDispatcher): own suggestions for /gfs and /call. */
@Mixin(value = CommandDispatcher.class, remap = false)
public abstract class MixinCommandDispatcher<S> {

    @Inject(method = "getCompletionSuggestions(Lcom/mojang/brigadier/ParseResults;I)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$suggestions(ParseResults<S> parse, int cursor, CallbackInfoReturnable<CompletableFuture<Suggestions>> cir) {
        try {
            Suggestions suggestions = TabAutocomplete.suggest(parse.getReader().getString(), cursor);
            if (suggestions != null) cir.setReturnValue(CompletableFuture.completedFuture(suggestions));
        } catch (Throwable ignored) {
        }
    }
}
