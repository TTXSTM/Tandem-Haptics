package io.github.ttxstm.tandem.neomixin;

import io.github.ttxstm.tandem.Motion;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read the adjusted render tick after the controller has handled speed and loop reset.
 * No GeckoLib dependency or changes to playback. The hook is optional when GeckoLib is absent. */
@Pseudo
@Mixin(targets="software.bernie.geckolib.animation.AnimationController",remap=false)
abstract class PlaybackMixin implements Motion.Clock {
    @Unique private double tandem$renderTick;
    @Unique private long tandem$frameNanos,tandem$loop;
    @Override public double tandem$position(){return tandem$renderTick;}
    @Override public long tandem$renderNanos(){return tandem$frameNanos;}
    @Override public long tandem$cycle(){return tandem$loop;}
    @Inject(method="processCurrentAnimation(DDZ)V",at=@At("RETURN"),require=0,remap=false)
    private void tandem$readRenderTime(double tick,double seekTime,boolean strict,CallbackInfo ci){
        tandem$recordTick(tick);
    }

    // GeckoLib 4.8.5 adds an AnimationState parameter. Keep the mod optional
    // by accepting the reference as Object without resolving it at class load.
    @Inject(method="processCurrentAnimation(DDZLsoftware/bernie/geckolib/animation/AnimationState;)V",
            at=@At("RETURN"),require=0,remap=false)
    private void tandem$readRenderTimeWithState(double tick,double seekTime,boolean strict,
                                                @Coerce Object state,CallbackInfo ci){
        tandem$recordTick(tick);
    }

    @Unique private void tandem$recordTick(double tick){
        if(tick==0 && tandem$renderTick>0)tandem$loop++;
        tandem$renderTick=tick;
        tandem$frameNanos=System.nanoTime();
    }
}
