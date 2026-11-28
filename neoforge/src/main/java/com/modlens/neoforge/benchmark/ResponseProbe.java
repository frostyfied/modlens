package com.modlens.neoforge.benchmark;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record ResponseProbe(long sentNanos) implements CustomPacketPayload {
    static final Type<ResponseProbe> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("modlens", "response_probe"));
    static java.util.function.LongConsumer received = unused -> {};

    @Override public Type<ResponseProbe> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playBidirectional(TYPE,
                ByteBufCodecs.VAR_LONG.map(ResponseProbe::new, ResponseProbe::sentNanos),
                (probe, context) -> {
                    if (context.flow().isServerbound()) context.reply(probe);
                    else received.accept(probe.sentNanos());
                });
    }
}
