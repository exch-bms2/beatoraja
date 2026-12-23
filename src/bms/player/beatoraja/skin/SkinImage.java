package bms.player.beatoraja.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.property.IntegerProperty;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

import bms.player.beatoraja.skin.property.TimerProperty;

import java.util.stream.Stream;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Array;

/**
 * スキンイメージ
 * 
 * @author exch
 */
public final class SkinImage extends SkinObject {
	
	/**
	 * イメージ
	 */
	private final SkinSource[] image;

	private final IntegerProperty ref;

	private TextureRegion currentImage;
	private int[] patch;
	private TextureRegion patchSource;
	private TextureRegion[] parts;
	private float scaleX, scaleY;

	public static void validatePatch(int[] p, int w, int h) {
		if (p.length != 4 || p[0] < 0 || p[1] < 0 || p[2] < 0 || p[3] < 0
				|| w > 0 && (long)p[0]+p[2] >= w || h > 0 && (long)p[1]+p[3] >= h)
			throw new IllegalArgumentException("Invalid ninepatch [left, top, right, bottom]");
	}

	public void setNinePatch(int[] patch, float sx, float sy) {
		this.patch = patch.clone();
		scaleX = sx;
		scaleY = sy;
		parts = new TextureRegion[9];
		for (int i = 0; i < 9; i++) parts[i] = new TextureRegion();
	}

	private void drawPatch(SkinObjectRenderer sprite, float x, float y) {
		if (currentImage == null || region.width <= 0 || region.height <= 0) return;
		int l = patch[0], t = patch[1], r = patch[2], b = patch[3];
		if (patchSource != currentImage) {
			int w = currentImage.getRegionWidth(), h = currentImage.getRegionHeight();
			validatePatch(patch, w, h);
			for (int i = 0; i < 9; i++) {
				int col = i%3, row = i/3;
				parts[i].setRegion(currentImage, col == 0 ? 0 : col == 1 ? l : w-r,
						row == 0 ? 0 : row == 1 ? t : h-b, col == 0 ? l : col == 1 ? w-l-r : r,
						row == 0 ? t : row == 1 ? h-t-b : b);
			}
			patchSource = currentImage;
		}
		float sx = Math.min(scaleX, region.width / Math.max(1,l+r));
		float sy = Math.min(scaleY, region.height / Math.max(1,t+b));
		for (int i = 0; i < 9; i++) {
			int col = i%3, row = i/3;
			float w = col == 0 ? l*sx : col == 1 ? region.width-(l+r)*sx : r*sx;
			float h = row == 0 ? t*sy : row == 1 ? region.height-(t+b)*sy : b*sy;
			if (w > 0 && h > 0) draw(sprite, parts[i],
					x + (col == 0 ? 0 : col == 1 ? l*sx : region.width-r*sx),
					y + (row == 0 ? region.height-t*sy : row == 1 ? b*sy : 0), w,h);
		}
	}
	
	private final Array<SkinSource> removedSources = new Array<SkinSource>();
	
	public SkinImage(int imageid) {
		this.image = new SkinSource[]{new SkinSourceReference(imageid)};
		ref = null;
	}

	public SkinImage(TextureRegion image) {
		this.image = new SkinSource[]{new SkinSourceImage(new TextureRegion[]{image}, 0, 0)};
		ref = null;
	}

	public SkinImage(TextureRegion[] image, int timer, int cycle) {
		this.image = new SkinSource[]{new SkinSourceImage(image, timer, cycle)};
		ref = null;
	}

	public SkinImage(TextureRegion[][] images, int timer, int cycle, int ref) {
		this(images, timer, cycle, IntegerPropertyFactory.getImageIndexProperty(ref));
	}

	public SkinImage(TextureRegion[][] images, int timer, int cycle, IntegerProperty ref) {
		this.image = Stream.of(images).map(image -> new SkinSourceImage(image, timer, cycle)).toArray(SkinSource[]::new);
		this.ref = ref;
	}

	public SkinImage(TextureRegion[] image, TimerProperty timer, int cycle) {
		this.image = new SkinSource[]{new SkinSourceImage(image, timer, cycle)};
		ref = null;
	}

	public SkinImage(TextureRegion[][] images, TimerProperty timer, int cycle, int ref) {
		this(images, timer, cycle, IntegerPropertyFactory.getImageIndexProperty(ref));
	}

	public SkinImage(TextureRegion[][] images, TimerProperty timer, int cycle, IntegerProperty ref) {
		this.image = Stream.of(images).map(image -> new SkinSourceImage(image, timer, cycle)).toArray(SkinSource[]::new);
		this.ref = ref;
	}

	public SkinImage(SkinSourceMovie movie) {
		this.image = new SkinSource[]{movie};
		this.setImageType(SkinObjectRenderer.TYPE_FFMPEG);
		ref = null;
	}

	public SkinImage(SkinSourceImage[] image, int ref) {
		this(image, IntegerPropertyFactory.getImageIndexProperty(ref));
	}

	public SkinImage(SkinSourceImage[] image, IntegerProperty ref) {
		this.image = image;
		this.ref = ref;
	}

	@Override protected boolean measureContent(long time, MainState state, boolean autoWidth, Rectangle box) {
		int value = ref != null ? ref.get(state) : 0;
		if (image == null || value < 0 || getImage(value < image.length ? value : 0, time, state) == null) return false;
		return super.measureContent(time, state, autoWidth, box);
	}

	@Override protected boolean needsLayer() { return patch != null && angle == 0; }

	public TextureRegion getImage(long time, MainState state) {
		return getImage(0 ,time, state);
	}

	public TextureRegion getImage(int value, long time, MainState state) {
		final SkinSource source = image[value];
		return source != null ? source.getImage(time, state) : null;
	}

	public boolean validate() {
		if(image == null) {
			return false;
		}
		
		boolean exist = false;
    	for(int i = 0;i < image.length;i++) {
    		if(image[i] != null) {
    			if(image[i].validate()) {
    				exist = true;
    			} else {
        			removedSources.add(image[i]);
        			image[i] = null;
    			}
    		}
    	}
    	
    	if(!exist) {
    		return false;
    	}

		return super.validate();
	}

	public void prepare(long time, MainState state) {
        prepare(time, state, 0, 0);
	}
	
	public void prepare(long time, MainState state, float offsetX, float offsetY) {		
        prepare(time, state, ref != null ? ref.get(state) : 0, offsetX, offsetY);
	}
	
	public void prepare(long time, MainState state, int value, float offsetX, float offsetY) {		
        if(image == null || value < 0) {
            draw = false;
            return;
        }
		super.prepare(time, state, offsetX, offsetY);
        if(value >= image.length) {
            value = 0;
        }
        currentImage = getImage(value, time, state);
        if(currentImage == null) {
            draw = false;
            return;        	
        }
	}

	public void draw(SkinObjectRenderer sprite) {
		if (patch != null && angle == 0) { drawPatch(sprite, region.x, region.y); return; }
    	if(image[0] instanceof SkinSourceMovie) {
    		setImageType(3);
            draw(sprite, currentImage, region.x, region.y, region.width, region.height);
    		setImageType(0);
    	} else {
            draw(sprite, currentImage, region.x, region.y, region.width, region.height);
    	}                    				
	}

	public void draw(SkinObjectRenderer sprite, float offsetX, float offsetY) {
		if (patch != null && angle == 0) { drawPatch(sprite, region.x + offsetX, region.y + offsetY); return; }
		if(image[0] instanceof SkinSourceMovie) {
			setImageType(3);
			draw(sprite, currentImage, region.x + offsetX, region.y + offsetY, region.width, region.height);
			setImageType(0);
		} else {
			draw(sprite, currentImage, region.x + offsetX, region.y + offsetY, region.width, region.height);
		}
	}

	public void draw(SkinObjectRenderer sprite, long time, MainState state, float offsetX, float offsetY) {
		prepare(time, state, offsetX, offsetY);
		if(draw) {
			draw(sprite);
		}
	}

    public void draw(SkinObjectRenderer sprite, long time, MainState state, int value, float offsetX, float offsetY) {
		prepare(time, state, value, offsetX, offsetY);
		if(draw) {
			draw(sprite);
		}
    }

    public void dispose() {
    	disposeAll(removedSources.toArray(SkinSource.class));
    	disposeAll(image);
    	setDisposed();
	}
}