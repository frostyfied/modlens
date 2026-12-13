package com.modlens.neoforge.benchmark;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public record ResponseProbe(long sentNanos) {
    static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("modlens", "response_probe"), () -> "1",
            NetworkRegistry.acceptMissingOr("1"), NetworkRegistry.acceptMissingOr("1"));
    static java.util.function.LongConsumer received = unused -> {};

    public static void register() {
        CHANNEL.registerMessage(0, ResponseProbe.class,
                (probe, buf) -> buf.writeVarLong(probe.sentNanos()),
                buf -> new ResponseProbe(buf.readVarLong()),
                (probe, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) {
                            CHANNEL.send(PacketDistributor.PLAYER.with(context::getSender), probe);
                        } else {
                            received.accept(probe.sentNanos());
                        }
                    });
                    context.setPacketHandled(true);
                });
    }
}
