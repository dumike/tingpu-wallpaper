"""Two independent samples of the 03 loop. Coordinates below are on its 720x1280 grid."""
from pathlib import Path
import subprocess
import cv2 as cv
import numpy as np

ART = Path("制作文件/Android/art")
SIZE = (1440, 3168)
ZERO = 112 / 255
FIT = .94
TRAVEL = np.float32([.05, .03])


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


def mountain_depth():
    # Place transitions in cloud banks. The distant ridges and both buildings
    # sit on broad rigid plateaus. No silhouette is warped by its own depth.
    d = np.zeros((1280, 720), np.float32)
    def ridge(z, points, sigma):
        m = np.zeros_like(d)
        cv.fillPoly(m, [np.int32(points)], 1.)
        np.maximum(d, z*cv.GaussianBlur(m, (0,0), sigma), out=d)
    ridge(.09, [(0,232),(67,202),(164,242),(250,274),(362,217),(405,147),(534,95),
                (568,0),(720,0),(720,700),(0,700)], 11)
    ridge(.19, [(0,375),(116,370),(209,289),(324,245),(380,255),(414,163),(501,129),
                (587,164),(719,60),(719,804),(0,805)], 12)
    ridge(.30, [(0,443),(74,444),(155,516),(206,517),(243,456),(284,383),(327,319),
                (401,317),(452,368),(484,455),(560,465),(655,424),(719,350),(719,861),(0,860)], 13)
    ridge(.365, [(0,498),(102,530),(193,599),(272,550),(350,490),(506,525),(620,497),
                 (719,423),(719,1040),(0,1040)], 16)
    ridge(ZERO, [(0,855),(202,827),(295,683),(328,609),(365,555),(422,535),(543,545),
                 (618,501),(719,473),(719,1279),(0,1279)], 12)
    # Keep the outline, roof finials and windows of the main pavilion fixed.
    d[d > ZERO-.001] = ZERO
    return d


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


def cloud_plate(src, mask):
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
    detail = image[278:352,58:181]
    detail = detail - cv.GaussianBlur(detail, (0,0), 9)
    patch = cv.resize(detail, (246,148), interpolation=cv.INTER_CUBIC)
    wash = cv.copyMakeBorder(patch, 0,1280-148,0,720-246,cv.BORDER_REFLECT_101)
    return np.clip(fill+wash*m[:,:,None]*.68,0,255).astype(np.uint8)


def prepare(src, crop, save):
    depth = mountain_depth()
    fixed, moving = silhouettes(src)
    a = alpha(src[:,:,1], fixed, moving)
    # Clear the entire moving envelope, plus an antialiasing guard band.
    cover = cv.dilate(np.maximum(fixed, moving), np.ones((17,17),np.uint8))
    cover = cv.GaussianBlur(np.minimum(1, cover*8), (0,0), 3)
    plate = cloud_plate(src, cv.dilate(a, np.ones((11,11),np.uint8)))
    ref = cv.resize(depth,(2160,3840))*(1-a)+a
    save(Path('制作文件/depth_source.png'), byte(cv.resize(ref,(720,1280),interpolation=cv.INTER_AREA)))
    save(Path('制作文件/FindX8Ultra_depth.png'), byte(crop(ref)))
    # RGB = fixed alpha, live key region, replacement coverage. Separate
    # underlying depth keeps the old silhouette out of the background lookup.
    matte = cv.merge([crop(byte(m)) for m in (cover,moving,fixed)])
    save(ART/'matte.png', matte)
    save(ART/'depth.png', byte(cv.resize(depth[:,77:659], (720,1584))/ZERO))
    save(ART/'mist.jpg', cv.resize(plate[:,77:659],(720,1584),interpolation=cv.INTER_CUBIC),
         [cv.IMWRITE_JPEG_QUALITY,96])


def renderer():
    def read(name):
        img = cv.imdecode(np.frombuffer((ART/name).read_bytes(),np.uint8),cv.IMREAD_UNCHANGED)
        return cv.resize(img, SIZE)
    plate = read('mist.jpg')
    cover,moving,fixed = cv.split(read('matte.png').astype(np.float32)/255)
    d = (read('depth.png').astype(np.float32)/255-1)*ZERO
    w,h = SIZE
    yy,xx = np.indices((h,w),np.float32)
    x = (xx+.5-w/2)*FIT+w/2-.5
    y = (yy+.5-h/2)*FIT+h/2-.5
    z = cv.remap(d,x,y,cv.INTER_LINEAR)
    def render(frame, tx, ty):
        dx,dy = TRAVEL*SIZE*FIT*(tx,ty)
        # Independent rigid front sample. The valley moves in the opposite
        # direction with respect to the stationary pavilion, never the front.
        fx,fy = x-np.float32(dx*(1-ZERO)), y-np.float32(dy*(1-ZERO))
        bx,by = x-z*np.float32(dx), y-z*np.float32(dy)
        for coord,limit in [(fx,w),(fy,h),(bx,w),(by,h)]:
            assert coord.min()>=2 and coord.max()<=limit-3
        background = cv.blendLinear(frame,plate,1-cover,cover)
        bg = cv.remap(background,bx,by,cv.INTER_CUBIC)
        fg = cv.remap(frame,fx,fy,cv.INTER_CUBIC)
        matte = alpha(frame[:,:,1],fixed,moving)
        a = cv.remap(matte,fx,fy,cv.INTER_LINEAR)
        return cv.blendLinear(bg,fg,1-a,a)
    return render
