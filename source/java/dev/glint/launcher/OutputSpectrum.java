package dev.glint.launcher;

import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Opt-in playback visualization. Only three levels leave the worker. */
final class OutputSpectrum {
  interface Listener {
    void onBands(float bass, float mid, float high);
    void onUnavailable();
  }

  // Serialize a quick stop/start so the previous output effect releases first.
  // No permanent worker or Activity reference in the executor.
  private final ThreadPoolExecutor worker = new ThreadPoolExecutor(
      0, 1, 500, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(),
      task -> new Thread(task, "Glint output spectrum"));
  private final Listener listener;
  private Capture active;

  OutputSpectrum(Listener listener) { this.listener = listener; }

  // Both lifecycle calls and listener callbacks run on the main thread.
  void start() {
    if (active != null) return;
    active = new Capture(this);
    worker.execute(active);
  }

  void stop() {
    if (active == null) return;
    active.owner = null;
    active.main.removeCallbacksAndMessages(null);
    active = null;
  }

  private static final class Capture implements Runnable {
    final Handler main = new Handler(Looper.getMainLooper());
    volatile OutputSpectrum owner;
    final float[] bands = new float[3];
    volatile boolean queued;
    final Runnable deliver = () -> {
      OutputSpectrum target = owner;
      if (target != null) target.listener.onBands(bands[0], bands[1], bands[2]);
      queued = false;
    };

    Capture(OutputSpectrum owner) { this.owner = owner; }

    @Override public void run() {
      if (owner == null) return;
      Visualizer effect = null;
      boolean enabled = false;
      try {
        int[] range = Visualizer.getCaptureSizeRange();
        if (range == null || range.length < 2) return;
        int size = Integer.highestOneBit(Math.min(1024, range[1]));
        if (size < Math.max(128, range[0]) || owner == null) return;
        effect = new Visualizer(0); // Android output mix, FFT only
        if (owner == null || effect.setCaptureSize(size) != Visualizer.SUCCESS) return;
        if (owner == null || effect.setEnabled(true) != Visualizer.SUCCESS) return;
        enabled = true;
        int rate = effect.getSamplingRate() / 1000; // Android reports millihertz
        if (rate <= 0) return;
        byte[] fft = new byte[size];
        while (owner != null) {
          // Back pressure also keeps the shared levels stable through onBands().
          if (!queued) {
            if (effect.getFft(fft) != Visualizer.SUCCESS) return;
            levels(fft, rate, bands);
            queued = true;
            main.post(deliver);
          }
          Thread.sleep(42);
        }
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      } catch (RuntimeException | LinkageError unavailable) {
        // Permission revoked, unavailable output effect or missing vendor library.
      } finally {
        if (enabled) try { effect.setEnabled(false); } catch (RuntimeException | LinkageError ignored) {}
        if (effect != null) try { effect.release(); } catch (RuntimeException | LinkageError ignored) {}
        if (owner != null) main.post(() -> {
          OutputSpectrum target = owner;
          if (target == null) return;
          target.stop();
          target.listener.onUnavailable();
        });
      }
    }
  }

  /** Peak in each band, with a one-count noise floor and compression for quiet passages. */
  static void levels(byte[] fft, int sampleRateHz, float[] out) {
    out[0] = out[1] = out[2] = 0;
    if (fft == null || fft.length < 4 || sampleRateHz <= 0) return;
    float binHz = sampleRateHz / (float) fft.length;
    // Bytes 0 and 1 are DC and Nyquist. Each remaining pair is signed real/imaginary.
    for (int i = 2; i + 1 < fft.length; i += 2) {
      float hz = (i / 2) * binHz;
      if (hz < 20) continue;
      if (hz > 16000) break;
      int band = hz < 250 ? 0 : hz < 3000 ? 1 : 2;
      int re = fft[i], im = fft[i + 1];
      out[band] = Math.max(out[band], re * re + im * im);
    }
    for (int i = 0; i < 3; i++) {
      float amplitude = Math.max(0, (float) Math.sqrt(out[i]) - 1.42f);
      out[i] = Math.min(1f, 1.125f * amplitude / (amplitude + 15f));
    }
  }
}
