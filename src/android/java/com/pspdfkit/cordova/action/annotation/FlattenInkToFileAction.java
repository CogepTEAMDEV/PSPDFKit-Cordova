package com.pspdfkit.cordova.action.annotation;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;

import com.pspdfkit.annotations.Annotation;
import com.pspdfkit.annotations.AnnotationType;
import com.pspdfkit.cordova.PSPDFKitPlugin;
import com.pspdfkit.cordova.action.BasicAction;
import com.pspdfkit.document.PdfDocument;
import com.pspdfkit.document.PdfDocumentLoader;
import com.pspdfkit.document.processor.PdfProcessor;
import com.pspdfkit.document.processor.PdfProcessorTask;

import org.apache.cordova.CallbackContext;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Writes a copy of a PDF file whose ink annotations (drawings, handwritten signatures) are flattened into the page
 * content, for viewers that do not draw ink annotations, such as the ones built on Android's PDF renderer. Works on a
 * file, without presenting it: the source file is never written, and its other annotations stay annotations.
 *
 * <p>Arguments: the source file and the output file, each a {@code file://} URI or a path. The output's folder must
 * exist; an existing output file is replaced. The output is written beside it first, then renamed, so a failure never
 * leaves a partial output file.
 *
 * <p>Answers {@code {"flattened": true}} when the copy was written, and {@code {"flattened": false}} when the file has
 * no ink annotation: nothing is written then. Any failure, a license that lacks the feature included, goes to the error
 * callback with its message.
 *
 * <p>Not exposed in {@code www/PSPDFKit.js}: call it with
 * {@code cordova.exec(success, error, "PSPDFKitPlugin", "flattenInkToFile", [source, output])}.
 */
public class FlattenInkToFileAction extends BasicAction {

  private static final int ARG_SOURCE_FILE = 0;
  private static final int ARG_OUTPUT_FILE = 1;

  public FlattenInkToFileAction(@NonNull String name, @NonNull PSPDFKitPlugin plugin) {
    super(name, plugin);
  }

  @Override
  protected void execAction(JSONArray args, CallbackContext callbackContext) {
    final Context context = getPlugin().cordova.getActivity().getApplicationContext();

    getPlugin().cordova.getThreadPool().execute(() -> {
      try {
        final File sourceFile = toFile(args.getString(ARG_SOURCE_FILE));
        final File outputFile = toFile(args.getString(ARG_OUTPUT_FILE));

        final JSONObject result = new JSONObject();
        result.put("flattened", flattenInk(context, sourceFile, outputFile));
        callbackContext.success(result);
      } catch (Exception exception) {
        callbackContext.error(exception.getMessage() != null ? exception.getMessage() : exception.toString());
      }
    });
  }

  private static boolean flattenInk(@NonNull Context context, @NonNull File sourceFile, @NonNull File outputFile)
      throws IOException {
    if (sourceFile.getCanonicalPath().equals(outputFile.getCanonicalPath())) {
      throw new IllegalArgumentException("The output file must not be the source file");
    }

    final PdfDocument document = PdfDocumentLoader.openDocument(context, Uri.fromFile(sourceFile));
    if (!hasInkAnnotation(document)) {
      return false;
    }

    final File partialFile = new File(outputFile.getPath() + ".part");
    try {
      try (OutputStream outputStream = new FileOutputStream(partialFile)) {
        final PdfProcessorTask task = PdfProcessorTask.fromDocument(document);
        task.changeAnnotationsOfType(AnnotationType.INK, PdfProcessorTask.AnnotationProcessingMode.FLATTEN);
        PdfProcessor.processDocumentAsync(task, outputStream).ignoreElements().blockingAwait();
      }

      if (!partialFile.renameTo(outputFile)) {
        throw new IOException("Cannot rename the flattened file to " + outputFile.getName());
      }
      return true;
    } finally {
      // Already gone after the rename; removes what a failure left.
      //noinspection ResultOfMethodCallIgnored
      partialFile.delete();
    }
  }

  private static boolean hasInkAnnotation(@NonNull PdfDocument document) {
    for (int pageIndex = 0; pageIndex < document.getPageCount(); pageIndex++) {
      for (Annotation annotation : document.getAnnotationProvider().getAnnotations(pageIndex)) {
        if (annotation.getType() == AnnotationType.INK) {
          return true;
        }
      }
    }
    return false;
  }

  /** Accepts a {@code file://} URI, as Capacitor's {@code Filesystem.getUri} gives it, or a path. */
  @NonNull
  private static File toFile(@NonNull String fileUriOrPath) {
    final Uri uri = Uri.parse(fileUriOrPath);

    if (uri.getScheme() == null) {
      return new File(fileUriOrPath);
    }
    if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
      return new File(uri.getPath());
    }
    throw new IllegalArgumentException("Not a file URI or a path: " + uri.getScheme());
  }
}
