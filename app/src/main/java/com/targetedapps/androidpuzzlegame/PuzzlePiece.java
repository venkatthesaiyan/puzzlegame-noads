package com.targetedapps.androidpuzzlegame;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ImageView;

/**
 * A custom ImageView representing a piece of a puzzle.
 * <p>
 * Each PuzzlePiece holds its position and size within the puzzle,
 * and tracks whether it is currently movable.
 */
public class PuzzlePiece extends ImageView {

    // Grid position of the puzzle piece
    public int xCoord;
    public int yCoord;

    // Dimensions of the puzzle piece
    public int pieceWidth;
    public int pieceHeight;

    // Indicates whether the piece can be moved
    public boolean canMove = true;

    // Constructors
    public PuzzlePiece(Context context) {
        super(context);
    }

    public PuzzlePiece(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public PuzzlePiece(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }
}
