package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

import com.bumptech.glide.Glide;

/** Event mark stays separate from the network image, including during Glide transitions. */
final class NotificationAvatar extends ImageView {
    enum Event {
        LIKE(R.drawable.ic_action_heart_filled, 0xffff628e),
        REPLY(R.drawable.ic_action_comments, 0xff4bd8ff),
        FOLLOW(R.drawable.ic_save_sheet_plus, 0xff64ecc1),
        APPROVED(R.drawable.ic_save_sheet_check, 0xff64ecc1),
        CREATOR(R.drawable.ic_player_play, 0xffc89aff),
        UPDATE(R.drawable.ic_smart_cache_bolt, 0xffffc45a);

        final int icon, color;
        Event(int icon, int color) { this.icon = icon; this.color = color; }

        static Event of(UpdateInboxStore.Entry entry) {
            if (UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category)) return CREATOR;
            if (!UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)) return UPDATE;
            if (ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(entry.socialType)) return REPLY;
            if (ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED.equals(entry.socialType)) return APPROVED;
            if (ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW.equals(entry.socialType)
                    || ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_REQUEST.equals(entry.socialType)) return FOLLOW;
            return LIKE;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path face = new Path();
    private final int surface, edge;
    private Event event;
    private Drawable glyph;

    NotificationAvatar(Context context) {
        super(context);
        setScaleType(ScaleType.CENTER_CROP);
        setOutlineProvider(ViewOutlineProvider.BOUNDS);
        setClipToOutline(true);
        surface = AppearanceTheme.raised(context);
        edge = AppearanceTheme.background(context);
    }

    void setEvent(Event next) {
        if (next == event) return;
        event = next;
        glyph = getContext().getDrawable(next.icon).mutate();
        glyph.setTint(0xff090c12);
        invalidate();
    }

    void member(String owner, String name, String image) {
        if (image != null && !image.isEmpty()) {
            AccountAvatarImages.bindUrl(this, owner, image);
        } else {
            AccountAvatarImages.track(this, owner);
            Glide.with(this).clear(this);
            setImageDrawable(new LibrarySocialStyle.Initial(getContext(), name));
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        float radius = Math.min(w, h) * .5f;
        face.rewind();
        face.addCircle(radius, radius, radius, Path.Direction.CW);
    }

    @Override protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.scale(52f / 56, 52f / 56);
        canvas.clipPath(face);
        canvas.drawColor(surface);
        super.onDraw(canvas);
        canvas.restoreToCount(save);
        if (glyph == null) return;
        float unit = Math.min(getWidth(), getHeight()) / 56f;
        float center = unit * 44;
        paint.setColor(edge);
        canvas.drawCircle(center, center, 12 * unit, paint);
        paint.setColor(event.color);
        canvas.drawCircle(center, center, 10 * unit, paint);
        int inset = event == Event.FOLLOW || event == Event.APPROVED ? 8 : 6;
        int from = Math.round(center - inset * unit), to = Math.round(center + inset * unit);
        glyph.setBounds(from, from, to, to);
        glyph.draw(canvas);
    }
}
