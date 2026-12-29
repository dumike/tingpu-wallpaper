"""Four independently sampled layers of the 03 loop. Coordinates below are on its 720x1280 grid."""
from pathlib import Path
import subprocess
import cv2 as cv
import numpy as np

ART = Path("制作文件/Android/art")
SIZE = (1440, 3168)
VALLEY = ART.parent/'res/drawable-nodpi/valley.jpg'
HORIZON = VALLEY.with_name('horizon.jpg')
FIT = .90
# One-sided travel relative to the fixed distant hills and left waterfalls.
PEAK = np.float32([.016, .008])
MIDDLE = np.float32([.0325, .015])
NEAR = np.float32([.0485, .0225])


def frames(ff, path, count):
    # OpenCV's default YUV conversion can assume BT.601. Honor both AVC tags here.
    cmd = [ff, '-nostdin', '-v', 'error', '-stream_loop', '1', '-i', str(path),
           '-frames:v', str(count), '-vf', 'scale=in_color_matrix=bt709:in_range=tv:out_range=pc',
           '-pix_fmt', 'bgr24', '-f', 'rawvideo', '-']
    with subprocess.Popen(cmd, stdout=subprocess.PIPE) as p:
        for _ in range(count):
            raw = p.stdout.read(2160 * 3840 * 3)
            yield np.frombuffer(raw, np.uint8).reshape(3840, 2160, 3)
        if p.wait():
            raise RuntimeError("Could not decode 03")


def ramp(x):
    t = np.clip(x, 0, 1)
    return t*t*(3-2*t)


def byte(a):
    return np.rint(np.clip(a, 0, 1)*255).astype(np.uint8)


def peak_mask(src):
    # The crown, two ledges of pines and the lower left spur all belong to
    # the same rock. Keep the narrow waterfall immediately to its left fixed.
    g = src[:,:,1].astype(np.float32)
    def zone(points, sigma=1.):
        m = np.zeros_like(g)
        cv.fillPoly(m, [np.int32(np.array(points)*3)], 1.)
        return cv.GaussianBlur(m, (0,0), sigma)

    roof = zone([(320,346),(338,345),(347,330),(380,330),(388,343),
                 (399,345),(399,351),(384,359),(390,372),(337,375),
                 (335,359),(321,353)])
    roof *= 1-ramp((g-62)/51)
    house = zone([(330,352),(339,349),(349,340),(372,340),(382,348),
                  (392,350),(382,355),(380,363),(376,380),(342,380),
                  (340,357),(332,355)])
    # Preserve openings between needles. The waterfall is much brighter
    # than the grey rock above it, so estimate the local background first.
    pine = zone([(331,361),(346,367),(335,399),(311,421),(298,424),
                 (272,420),(283,403),(275,396),(287,380),(309,369)], 3)
    pine = np.maximum(pine,zone([(252,449),(273,431),(299,418),(302,461),
                                  (270,482),(245,486),(242,468)], 3))
    sky = np.clip(cv.dilate(g,np.ones((45,45),np.uint8)),102,186)
    pine *= 1-ramp((g-.50*sky)/(.35*sky))
    face = zone([(342,370),(390,359),(404,383),(405,445),(392,511),
                 (342,583),(285,606),(262,567),(274,502),(271,477),
                 (274,454),(283,438),(295,428),(301,400),(311,390),
                 (321,385),(321,376)], 2)
    # Zone 1 continues all the way to the right. Keep the entire main falls
    # inside the solid face, including the bright water against the dark rock.
    ridge = zone([(377,369),(390,345),(391,334),(398,324),(401,305),
                  (396,299),(397,278),(409,254),(414,241),(418,223),
                  (426,203),(440,190),(460,183),(478,165),(497,154),
                  (524,165),(541,163),(558,177),(578,187),(590,180),
                  (604,176),(613,163),(621,161),(634,151),(652,135),
                  (680,107),(720,77),(720,668),
                  (424,667),(338,534),(328,402)], 3)
    # Key the skyline only in a narrow band. Preserve the light gaps in the
    # projecting pines without picking up the pale, more distant ridge.
    crown = zone([(377,286),(389,251),(389,216),(409,198),(414,175),
                  (441,174),(457,142),(481,131),(511,136),(521,140),
                  (550,140),(562,156),(577,167),(592,166),(606,149),
                  (627,140),(654,112),(667,149),(583,206),(475,199),
                  (439,226),(425,267),(405,283),(405,306),(391,300)], 5)
    crown *= ramp((sky-g-6)/36)
    saddle = zone([(336,376),(389,356),(452,370),(591,342),(720,313),
                   (720,667),(506,710),(378,656),(315,695),(255,678),
                   (254,559),(285,528),(305,413)], 22)
    foot = zone([(277,510),(350,529),(353,677),(327,727),(270,761),
                 (222,746),(213,702),(221,660),(246,635),(255,597),
                 (255,551)], 10)
    trees = zone([(230,536),(245,520),(284,514),(283,579),(245,576),
                  (231,555)],4)*(1-ramp((g-62)/50))
    y = np.arange(len(g),dtype=np.float32)[:,None]/3
    foot *= 1-ramp((y-675)/87)
    return np.maximum.reduce([roof,house,pine,face,ridge,crown,saddle,foot,trees])


def middle_mask(src):
    # Trace the artwork at 4K. Color keys are confined to a narrow trimap;
    # solid regions preserve the light roof highlights and open windows.
    g = src[:,:,1].astype(np.float32)
    def zone(points, sigma=1.0):
        mask = np.zeros_like(g)
        cv.fillPoly(mask,[np.int32(np.array(points)*3)],1.)
        return cv.GaussianBlur(mask,(0,0),sigma)
    def ink(points, dark, light, sigma=2.):
        return zone(points,sigma)*(1-ramp((g-dark)/(light-dark)))

    # Two roof tiers, finials, the railing, and the projecting right eave.
    roof = ink([(356,646),(389,643),(395,628),(373,611),(375,597),
                (411,595),(439,569),(510,570),(531,594),(576,596),
                (573,612),(541,628),(545,636),(575,628),(580,671),
                (489,708),(374,704),(367,665),(357,660)], 46,101)
    house = zone([(389,693),(390,666),(369,655),(388,655),(401,650),
                  (402,644),(413,644),(413,621),(391,615),(411,609),
                  (424,604),(434,596),(441,586),(502,586),(516,600),
                  (535,609),(556,612),(551,618),(534,625),(534,643),
                  (563,644),(566,681),(552,703),(400,746),(375,708)], 1.2)
    house = np.maximum(house,zone([(408,612),(428,604),(441,582),(457,586),
                                    (501,586),(521,602),(552,612),(538,616),
                                    (443,613),(417,617)],1.3))
    # Leave the gaps between the needles open to the falling water.
    pine = ink([(566,560),(588,542),(600,527),(630,524),(651,532),
                (663,548),(661,625),(610,639),(566,643),(535,636),
                (541,621),(565,611),(554,591),(575,576),(565,574)], 69,145, 4)
    # Suppress the grey valley in the spaces between the branches.
    local = cv.dilate(g, np.ones((63,63),np.uint8))
    pine *= ramp((local-g-7)/39)
    # Mountaintop on the right and its receding, fog-softened lower contours.
    cliff = zone([(720,394),(684,428),(672,478),(665,534),(644,562),
                  (618,597),(592,637),(562,645),(551,678),(441,702),
                  (389,698),(358,728),(336,774),(314,804),(306,874),
                  (343,913),(420,945),(490,922),(508,1000),
                  (552,1052),(720,1060)],18)
    # Zone 2 includes the lower cascade, its banks and the projecting spur.
    # Fade below the rocks in the mist, clear of the waterfall itself.
    low = zone([(310,723),(720,734),(720,1045),(609,1033),(536,1048),
                (468,1026),(415,1011),(438,955),(421,938),
                (349,908),(308,863)], 45)
    y = np.arange(len(g),dtype=np.float32)[:,None]/3
    cliff += (low-cliff)*ramp((y-812)/82)
    wall = ink([(375,690),(417,686),(433,871),(400,906),(351,917),
                (295,878),(302,824),(291,784),(309,766),(320,743),
                (344,735),(341,716),(366,713)], 91,162, 7)
    wall *= 1-ramp((y-842)/65)
    branches = ink([(305,714),(315,693),(362,674),(385,680),(393,723),
                    (346,729),(318,718)],79,154,5)
    maple = ink([(268,790),(288,756),(339,747),(347,804),(284,813)],
                86,148, 6)
    return np.maximum.reduce([roof,house,pine,cliff,wall,branches,maple])


def silhouettes(src):
    # Full 4K trimap. Keep fine needles, the spaces between the legs and sword,
    # and the uneven lip of the cliff. The cape and red leaf are keyed per frame.
    green = src[:,:,1].astype(np.float32)
    def zone(points, blur=1.0):
        a = np.zeros_like(green)
        cv.fillPoly(a, [np.int32(np.array(points)*3)], 1.)
        return cv.GaussianBlur(a, (0,0), blur)
    pine = zone([(0,556),(44,568),(85,576),(102,620),(75,643),(92,649),
                 (114,644),(166,653),(195,677),(192,686),(223,704),(230,729),
                 (195,731),(163,718),(137,717),(161,742),(206,745),(233,782),
                 (230,801),(134,803),(108,789),(82,827),(0,863)], 3)
    # Estimate clear-sky brightness beside thin branches and retain their ink.
    local = cv.dilate(green, np.ones((41,41),np.uint8))
    sky = np.clip(cv.GaussianBlur(local, (0,0), 5), 68, 174)
    trees = pine * (1-ramp((green-.40*sky)/(.49*sky)))
    trees = np.maximum(trees, zone([(0,644),(42,676),(93,660),(114,654),(145,659),
                                   (171,670),(178,683),(113,687),(68,685),(0,724)], 5))
    edge = [(0,770),(55,772),(90,806),(103,868),(112,925),(126,936),
            (168,925),(182,921),(196,911),(213,915),(266,912),(277,910),
            (287,905),(304,906),(321,913),(335,929),(355,938),(365,951),
            (367,990),(393,1013),(401,1058),(415,1096),(444,1093),
            (463,1086),(505,1100),(517,1124),(550,1128),(584,1142),
            (615,1118),(648,1105),(686,1109),(720,1093)]
    rock = zone(edge+[(720,1280),(0,1280)], 1.8)
    fringe = cv.dilate(rock,np.ones((87,87),np.uint8))
    rock = np.maximum(rock, fringe*(1-ramp((green-45)/71)))
    # Use the live pixels only in this corridor, so the moving hem is never
    # stamped into the static mask. Small drifting leaves use the same key.
    moving = zone([(45,760),(115,768),(190,788),(216,792),(239,757),
                   (277,762),(278,840),(299,876),(283,893),(268,891),
                   (265,921),(219,921),(212,911),(176,912),(149,937),(61,950)], 3)
    solid = zone([(240,795),(257,800),(250,827),(219,865),(205,877),(218,848)], 2)
    return np.maximum(np.maximum(trees, rock), solid), moving


def alpha(green, fixed, moving):
    return np.maximum(fixed, moving*(1-ramp((green.astype(np.float32)-42)/83)))


def cloud_plate(src, mask, cloud_bottom=352):
    # Normalized multiscale fill, using only clear background samples at each
    # scale. Fine ink-wash variation comes from a cloud patch in the same shot.
    m = cv.resize(mask, (720,1280), interpolation=cv.INTER_AREA)
    image = cv.resize(src, (720,1280), interpolation=cv.INTER_AREA).astype(np.float32)
    clear = (m < .02).astype(np.float32)
    levels = [np.dstack((image*clear[:,:,None], clear))]
    for _ in range(8):
        levels.append(cv.pyrDown(levels[-1]))
    for i,layer in enumerate(reversed(levels)):
        weight = layer[:,:,3:]
        color = layer[:,:,:3] / np.maximum(weight, 1.e-5)
        if i:
            prev = cv.pyrUp(fill, dstsize=layer.shape[1::-1])
            color = prev + (color-prev)*ramp(weight/.055)
        fill = color
    # Diffuse the reconstructed field under the silhouette while preserving
    # the unoccluded samples as fixed boundary conditions.
    for _ in range(10):
        fill = np.where(clear[:,:,None] > 0, image, cv.GaussianBlur(fill,(0,0),4))
    detail = image[278:cloud_bottom,58:181]
    detail = detail - cv.GaussianBlur(detail, (0,0), 9)
    patch = cv.resize(detail, (246,148), interpolation=cv.INTER_CUBIC)
    wash = cv.copyMakeBorder(patch, 0,1280-148,0,720-246,cv.BORDER_REFLECT_101)
    return np.clip(fill+wash*m[:,:,None]*.68,0,255).astype(np.uint8)


def valley_plate(src, occluders):
    # Continue real rock and spray behind the crown from the waterfall above.
    # Keep the falling red leaves outside this sample. Fade it into the same
    # patch of mist that is exposed along the two eaves.
    image = cv.resize(src,(720,1280),interpolation=cv.INTER_AREA).astype(np.float32)
    # Stop above the small leaf at the bottom of the cloud sample. It would
    # otherwise repeat in exposed mist on both large background plates.
    fill = cloud_plate(src,cv.dilate(occluders,np.ones((17,17),np.uint8)),346)
    fill = cv.GaussianBlur(fill.astype(np.float32),(0,0),4)
    y,x = np.indices((1280,720),np.float32)
    plume = ramp((y-493)/34)*ramp((605-y)/58)*ramp((x-544)/25)*ramp((660-x)/24)
    # Follow the fall's slight leftward slope behind the moving right pine.
    patch = image[396:508,550:666]
    streaks = patch-cv.GaussianBlur(patch,(0,0),11)
    fill[493:605,544:660] += streaks*(.82*plume[493:605,544:660,None])
    # Continue variations of the cliff behind the roof into soft spray.
    cloud = image[245:409,45:234]
    texture = np.clip(cloud-cv.GaussianBlur(cloud,(0,0),6),-13,13)
    blend = ramp((y-495)/38)*ramp((927-y)/44)*ramp((x-258)/45)
    grain = cv.resize(texture,(462,432),interpolation=cv.INTER_CUBIC)
    fill[495:927,258:720] += grain*blend[495:927,258:720,None]*.86
    return np.clip(fill,0,255).astype(np.uint8)


def guard(mask):
    # Cover edge contamination and the footprint of the resampling filter.
    m = cv.dilate(mask, np.ones((17,17),np.uint8))
    return cv.GaussianBlur(np.minimum(1,m*8), (0,0), 3)


def removal(mask, feather):
    # Cover ink outside the hard matte, feathering only the replacement.
    dist = cv.distanceTransform((mask<.11).astype(np.uint8),cv.DIST_L2,5)
    return 1-ramp((dist-5)/feather)


def horizon_plate(src, occluders):
    # The fixed plate must contain neither the cliff nor its waterfall.
    horizon = cloud_plate(src,cv.dilate(occluders,np.ones((17,17),np.uint8)),346)
    image = cv.resize(src,(720,1280),interpolation=cv.INTER_AREA).astype(np.float32)
    # Extend distant ink-wash ridges behind the crown with texture sampled
    # above the left valley, well away from the moving mountain.
    distant = image[121:265,117:379]
    ridge = cv.resize(distant-cv.GaussianBlur(distant,(0,0),17),(358,230))
    y,x = np.indices((230,358),np.float32)
    fade = ramp(x/36)*ramp((274-x)/79)*ramp(y/45)*ramp((230-y)/55)
    patch = horizon[91:321,362:720]
    patch[:] = np.clip(patch+ridge*fade[:,:,None]*.72,0,255)
    y,x = np.indices((430,311),np.float32)
    cloud = image[224:366,38:204]
    grain = cv.resize(cloud-cv.GaussianBlur(cloud,(0,0),8),(311,430))
    detail = grain*.8
    patch = horizon[300:730,194:505]
    fade = ramp(x/30)*ramp((310-x)/30)*ramp(y/27)*ramp((429-y)/48)
    patch[:] = np.clip(patch+np.clip(detail,-18,18)*fade[:,:,None],0,255)
    # Continue the bright left waterfall behind the needles. Stop sampling
    # before the first branch, even at the bottom of the reconstructed strip.
    y,x = np.indices((83,55),np.float32)
    curtain = cv.remap(image,np.minimum(x+236+y*.111,275),375+y*.516,cv.INTER_LINEAR)
    weight = ramp(y/18)*ramp((79-y)/36)*ramp((x-2)/11)*ramp((48-x)/14)
    patch = horizon[402:485,236:291]
    patch[:] = cv.blendLinear(patch.astype(np.float32),curtain,1-weight,weight)
    return horizon


def prepare(src, crop, save):
    fixed, moving = silhouettes(src)
    a = alpha(src[:,:,1], fixed, moving)
    cover = guard(np.maximum(fixed,moving))
    plate = cloud_plate(src, cv.dilate(a, np.ones((11,11),np.uint8)))
    middle = middle_mask(src)
    peak = peak_mask(src)
    # Each lower layer must be free of every silhouette in front of it.
    # Use live video outside the disocclusion zones, including both falls.
    # AAPT2 zeros RGB at fully transparent pixels. The fill must cover even
    # the faintest tips of both cutouts so those mask bytes survive packing.
    hidden = np.maximum.reduce([middle,removal(middle,42),cover])
    cleared = np.maximum.reduce([peak,removal(peak,15),hidden])
    # Close narrow strips of original rock left between adjacent cutouts in
    # the lower fog. Keep the live water intact above the pavilion roof.
    fog = cleared[3*550:]
    closed = cv.morphologyEx(fog,cv.MORPH_CLOSE,np.ones((115,115),np.uint8))
    fade = ramp(np.arange(len(fog),dtype=np.float32)[:,None]/108)
    fog += fade*np.maximum(0,cv.GaussianBlur(closed,(0,0),9)-fog)
    occlusion = np.maximum(a,middle)
    valley = valley_plate(src,occlusion)
    horizon = horizon_plate(src,np.maximum(occlusion,peak))
    ref = peak*(PEAK[0]/NEAR[0])
    ref += (MIDDLE[0]/NEAR[0]-ref)*middle
    ref += (1-ref)*a
    save(Path('制作文件/depth_source.png'), byte(cv.resize(ref,(720,1280),interpolation=cv.INTER_AREA)))
    save(Path('制作文件/FindX8Ultra_depth.png'), byte(crop(ref)))
    # OpenCV writes BGR(A). matte RGB: fixed, moving key, front removal.
    # depth RGBA: peak, middle, peak fill, background fill (straight alpha).
    save(ART/'matte.png',cv.merge([crop(byte(m)) for m in (cover,moving,fixed)]))
    save(ART/'depth.png',cv.merge([crop(byte(m)) for m in (hidden,middle,peak,cleared)]))
    VALLEY.parent.mkdir(parents=True,exist_ok=True)
    for path,image in [(ART/'mist.jpg',plate),(VALLEY,valley),(HORIZON,horizon)]:
        save(path,cv.resize(image[:,77:659],(720,1584),interpolation=cv.INTER_CUBIC),
             [cv.IMWRITE_JPEG_QUALITY,96])


def renderer():
    def read(path):
        img = cv.imdecode(np.frombuffer(path.read_bytes(),np.uint8),cv.IMREAD_UNCHANGED)
        return cv.resize(img, SIZE)
    plate, valley, horizon = read(ART/'mist.jpg'), read(VALLEY), read(HORIZON)
    cover,moving,fixed = cv.split(read(ART/'matte.png').astype(np.float32)/255)
    hidden,mid,peak,cleared = cv.split(read(ART/'depth.png').astype(np.float32)/255)
    w,h = SIZE
    yy,xx = np.indices((h,w),np.float32)
    x = (xx+.5-w/2)*FIT+w/2-.5
    y = (yy+.5-h/2)*FIT+h/2-.5
    def render(frame,tx,ty):
        motion = np.float32(SIZE)*FIT*np.float32([tx,ty])
        # The camera never pans the base video. Move both color and opacity
        # of each rigid cutout by exactly the same offset, back to front.
        base = cv.blendLinear(frame,horizon,1-cleared,cleared)
        scene = cv.remap(base,x,y,cv.INTER_CUBIC)
        for travel,mask,fill,remove in [(PEAK,peak,valley,hidden),
                                         (MIDDLE,mid,plate,cover),
                                         (NEAR,alpha(frame[:,:,1],fixed,moving),None,None)]:
            dx,dy = travel*motion
            u,v = x-dx,y-dy
            assert u.min()>=2 and u.max()<=w-3 and v.min()>=2 and v.max()<=h-3
            layer = frame if fill is None else cv.blendLinear(frame,fill,1-remove,remove)
            rgb = cv.remap(layer,u,v,cv.INTER_CUBIC)
            opacity = cv.remap(mask,u,v,cv.INTER_LINEAR)
            scene = cv.blendLinear(scene,rgb,1-opacity,opacity)
        return scene
    return render
