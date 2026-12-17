package uz.obo.platform.catalog.domain.importing;

import java.util.List;

/**
 * One line of an import file as it was read, before anything is made of it.
 *
 * @param number where the line is in the file, counting from one, so that whoever made the file can
 *     find it
 * @param cells the text of each cell, left to right; a whole number is its digits
 */
public record SheetLine(int number, List<String> cells) {

  public SheetLine {
    cells = List.copyOf(cells);
  }
}
