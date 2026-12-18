package net.modfingerprint.check;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.CloseScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.SignEditorOpenS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.modfingerprint.detection.Detection;
import net.modfingerprint.detection.DetectionType;

import java.util.List;

public final class PhantomSignPacketBuilder {

    private PhantomSignPacketBuilder() {}

    public static void sendBatch(ServerPlayerEntity player, BlockPos pos, List<Detection> batch) {
        if (batch.size() > 4) {
            throw new IllegalArgumentException("Batch has 4 lines max, got " + batch.size());
        }

        BlockState originalState = player.getEntityWorld().getBlockState(pos);
        BlockState signState = Blocks.OAK_SIGN.getDefaultState();

        SignBlockEntity phantomSign = new SignBlockEntity(pos, signState);
        phantomSign.setWorld(player.getEntityWorld());
        SignText signText = new SignText();
        for (int i = 0; i < batch.size(); i++) {
            signText = signText.withMessage(i, toText(batch.get(i)));
        }
        phantomSign.setText(signText, true);

        var handler = player.networkHandler;
        handler.sendPacket(new BlockUpdateS2CPacket(pos, signState));
        handler.sendPacket(BlockEntityUpdateS2CPacket.create(phantomSign));
        handler.sendPacket(new SignEditorOpenS2CPacket(pos, true));
        handler.sendPacket(new CloseScreenS2CPacket(0));
        handler.sendPacket(new BlockUpdateS2CPacket(pos, originalState));
    }

    private static Text toText(Detection d) {
        return switch (d.type()) {
            case TRANSLATION_KEY -> Text.translatable(d.key());
            case KEYBIND -> Text.keybind(d.key());
        };
    }
}
