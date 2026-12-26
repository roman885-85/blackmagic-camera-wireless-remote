// pdfpages вход.pdf префикс dpi [страницы 1-3,7] — страницы PDF в PNG (CoreGraphics)
#import <Foundation/Foundation.h>
#import <CoreGraphics/CoreGraphics.h>
#import <ImageIO/ImageIO.h>
int main(int c, const char** v) { @autoreleasepool {
  if (c < 4) return 1; NSURL* u = [NSURL fileURLWithPath:@(v[1])]; CGPDFDocumentRef d = CGPDFDocumentCreateWithURL((__bridge CFURLRef)u); if (!d) { fprintf(stderr, "не открыть\n"); return 2; }
  size_t n = CGPDFDocumentGetNumberOfPages(d); double k = atof(v[3]) / 72; NSMutableIndexSet* w = [NSMutableIndexSet indexSet];
  if (c > 4) for (NSString* p in [@(v[4]) componentsSeparatedByString:@","]) { NSArray* q = [p componentsSeparatedByString:@"-"]; NSInteger a = [q[0] integerValue], b = [q.lastObject integerValue]; [w addIndexesInRange:NSMakeRange(a, b - a + 1)]; } else [w addIndexesInRange:NSMakeRange(1, n)];
  printf("страниц %zu\n", n); NSMutableArray* js = [NSMutableArray array]; [w enumerateIndexesUsingBlock:^(NSUInteger i, BOOL* s) { if (i <= n) [js addObject:@(i)]; }];
  dispatch_apply(js.count, dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^(size_t t) { @autoreleasepool { CGPDFDocumentRef dd = CGPDFDocumentCreateWithURL((__bridge CFURLRef)u); size_t i = [js[t] unsignedIntegerValue]; CGPDFPageRef p = CGPDFDocumentGetPage(dd, i); CGRect r = CGPDFPageGetBoxRect(p, kCGPDFMediaBox); size_t W = lround(r.size.width * k), H = lround(r.size.height * k);
    CGColorSpaceRef cs = CGColorSpaceCreateWithName(kCGColorSpaceSRGB); CGContextRef g = CGBitmapContextCreate(0, W, H, 8, 0, cs, kCGImageAlphaNoneSkipLast); CGContextSetRGBFillColor(g, 1, 1, 1, 1); CGContextFillRect(g, CGRectMake(0, 0, W, H)); CGContextScaleCTM(g, k, k); CGContextTranslateCTM(g, -r.origin.x, -r.origin.y); CGContextDrawPDFPage(g, p);
    CGImageRef m = CGBitmapContextCreateImage(g); NSString* o = [NSString stringWithFormat:@"%s%02zu.png", v[2], i]; CGImageDestinationRef e = CGImageDestinationCreateWithURL((__bridge CFURLRef)[NSURL fileURLWithPath:o], CFSTR("public.png"), 1, 0); CGImageDestinationAddImage(e, m, 0); CGImageDestinationFinalize(e); CFRelease(e); CGImageRelease(m); CGContextRelease(g); CGColorSpaceRelease(cs); CGPDFDocumentRelease(dd); } });
  return 0; } }
