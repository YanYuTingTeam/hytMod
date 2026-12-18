package cn.yanyuting.clientmod.player.nametag;

import net.minecraft.client.shader.Framebuffer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/** Share the world's color texture, but keep a private copy of the terrain depth. */
final class PlateDepth {
    private int target, depth, color, sourceDepth, width, height;
    private boolean ready;

    boolean capture(Framebuffer main) {
        if (main.framebufferObject <= 0
                || main.depthBuffer <= 0
                || main.framebufferTexture <= 0
                || !GLContext.getCapabilities().OpenGL30
                || GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING) != main.framebufferObject
                || GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) != main.framebufferObject)
            return false;

        boolean clipped = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            if (!matches(main)) create(main);
            if (!ready) return false;
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
            if (clipped) GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL30.glBlitFramebuffer(
                    0, 0, width, height, 0, 0, width, height,
                    GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
            return true;
        } finally {
            if (clipped) GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.framebufferObject);
        }
    }

    private boolean matches(Framebuffer main) {
        return color == main.framebufferTexture
                && sourceDepth == main.depthBuffer
                && width == main.framebufferTextureWidth
                && height == main.framebufferTextureHeight;
    }

    private void create(Framebuffer main) {
        clear();
        color = main.framebufferTexture;
        sourceDepth = main.depthBuffer;
        width = main.framebufferTextureWidth;
        height = main.framebufferTextureHeight;
        int old = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        try {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, sourceDepth);
            if (GL30.glGetRenderbufferParameteri(GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_SAMPLES) != 0)
                return;
            int format = GL30.glGetRenderbufferParameteri(
                    GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_INTERNAL_FORMAT);
            depth = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depth);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, format, width, height);
            target = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
            GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                    GL11.GL_TEXTURE_2D, color, 0);
            GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                    GL30.GL_RENDERBUFFER, depth);
            ready = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
        } finally {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, old);
        }
    }

    void draw(Framebuffer main, Runnable names) {
        int previous = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            if (ready && previous == main.framebufferObject && matches(main))
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
            names.run();
        } finally {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previous);
        }
    }

    void clear() {
        if (target != 0) GL30.glDeleteFramebuffers(target);
        if (depth != 0) GL30.glDeleteRenderbuffers(depth);
        target = depth = color = sourceDepth = 0;
        ready = false;
    }
}
